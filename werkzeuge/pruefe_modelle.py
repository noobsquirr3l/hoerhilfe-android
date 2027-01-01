"""Wie gut trennen die Netze Stimmen, je nach Fensterlänge? Reine Vorabmessung."""
import glob, time, sys
import numpy as np, onnxruntime, soundfile, kaldi_native_fbank as knf
RATE = 16000
random = np.random.default_rng(1)

def features(samples, scale=32768):
    options = knf.FbankOptions(); options.frame_opts.dither = 0; options.frame_opts.window_type = "hamming"
    options.frame_opts.samp_freq = RATE; options.mel_opts.num_bins = 80; options.frame_opts.snip_edges = True
    bank = knf.OnlineFbank(options); bank.accept_waveform(RATE, (samples * scale).tolist()); bank.input_finished()
    matrix = np.stack([bank.get_frame(i) for i in range(bank.num_frames_ready)])
    return (matrix - matrix.mean(0)).astype(np.float32)

def speech_only(samples):
    frames = samples[:len(samples) // 320 * 320].reshape(-1, 320)
    level = np.sqrt((frames ** 2).mean(1)); return frames[level > np.percentile(level, 95) * 0.1].ravel()

speakers = {}
for path in sorted(glob.glob("sprache/LibriSpeech/dev-clean-2/*/*/*.flac")):
    speakers.setdefault(path.split("/")[-3], []).append(path)
def pitch(samples):
    found = []
    for begin in range(0, 20 * RATE, 800):
        frame = samples[begin:begin + 800] - samples[begin:begin + 800].mean(); spectrum = np.fft.rfft(frame, 2048)
        likeness = np.fft.irfft(abs(spectrum) ** 2)[:400]; lag = 45 + np.argmax(likeness[45:230])
        if likeness[lag] > 0.5 * likeness[0]: found.append(RATE / lag)
    return np.median(found)
audio = {name: speech_only(np.concatenate([soundfile.read(p)[0] for p in paths])) for name, paths in speakers.items()}
tone = {n: pitch(a) for n, a in audio.items()}
print(len(audio), "speakers, pitch", sorted(round(t) for t in tone.values()), "min seconds", min(map(len, audio.values())) / RATE)

def eer(own, other):
    limits = np.sort(np.concatenate([own, other])); misses = np.searchsorted(np.sort(own), limits) / len(own)
    alarms = 1 - np.searchsorted(np.sort(other), limits) / len(other); best = np.argmin(abs(misses - alarms)); return (misses[best] + alarms[best]) / 2, limits[best]

for path in sorted(glob.glob("modelle/*.onnx")):
    options = onnxruntime.SessionOptions(); options.intra_op_num_threads = 1
    session = onnxruntime.InferenceSession(path, options); entry = session.get_inputs()[0].name
    scale = 1 if "3dspeaker" in path else 32768
    def embed(samples):
        vector = session.run(None, {entry: features(samples, scale)[None]})[0][0]; return vector / np.linalg.norm(vector)
    print("\n" + path.split("/")[-1])
    for enroll_seconds in (10, 20):
        for window in (0.5, 0.8, 1.0, 1.5, 2.0):
            size = int(window * RATE); start = enroll_seconds * RATE
            def reference(samples):
                chunk = samples[:start]; parts = [embed(chunk[i:i + size]) for i in range(0, len(chunk) - size + 1, size // 2)]
                mean = np.sum(parts, 0); return mean / np.linalg.norm(mean)
            names = list(audio); refs = np.stack([reference(audio[n]) for n in names]); own, other, same = [], [], []
            began = time.time(); count = 0
            for row, name in enumerate(names):
                for offset in random.integers(20 * RATE, len(audio[name]) - size, 25):
                    scores = refs @ embed(audio[name][offset:offset + size]); count += 1
                    own.append(scores[row]); mask = np.arange(len(names)) != row; other += list(scores[mask])
                    same += [scores[k] for k, n in enumerate(names) if k != row and abs(np.log2(tone[n] / tone[name])) < 0.17]
            print(f"  enroll {enroll_seconds}s window {window}s error {eer(np.array(own), np.array(other))[0]:.1%} similar pitch {eer(np.array(own), np.array(same))[0]:.1%} limit {eer(np.array(own), np.array(other))[1]:.2f} {1000 * (time.time() - began) / count:.0f} ms")
