"""Baut die beiden Testaufnahmen in app/src/androidTest/assets aus einem Satz von LibriSpeech (CC BY 4.0, siehe README).

Aufruf im Ordner ausgabe, wo auch sprache/ liegt: python ../werkzeuge/baue_testaufnahme.py
sprache_sauber.wav: 1,2 s Stille, der Satz, kurze Stille. sprache_verrauscht.wav: dasselbe doppelt so laut und mit selbst erzeugtem Rauschen.
"""
import os

import numpy as np
import scipy.signal
import soundfile

SOURCE = "sprache/LibriSpeech/dev-clean-2/84/121550/84-121550-0012.flac"
TARGET = os.path.join(os.path.dirname(os.path.abspath(__file__)), "../app/src/androidTest/assets")
RATE, NOISE_BELOW_SPEECH = 48000, 6  # Hertz, Dezibel

speech, rate = soundfile.read(SOURCE)
speech = scipy.signal.resample_poly(speech, RATE // rate, 1)
clean = np.concatenate([np.zeros(int(1.2 * RATE)), speech, np.zeros(RATE // 5)])
clean *= 0.05 / np.sqrt((clean ** 2).mean())

# Rosa Rauschen: Tiefes ist stärker als Hohes, ähnlich wie ein Lüfter.
spectrum = np.fft.rfft(np.random.default_rng(84).normal(size=len(clean)))
frequency = np.fft.rfftfreq(len(clean), 1 / RATE)
noise = np.fft.irfft(spectrum / np.sqrt(np.maximum(frequency, 50)), len(clean))
noise *= np.sqrt((clean ** 2).mean()) * 2 * 10 ** (-NOISE_BELOW_SPEECH / 20) / np.sqrt((noise ** 2).mean())

noisy = 2 * clean + noise
assert np.abs(noisy).max() < 1, "übersteuert"
for name, sound in (("sprache_sauber", clean), ("sprache_verrauscht", noisy)):
    soundfile.write(f"{TARGET}/{name}.wav", sound, RATE, "PCM_16")
    print(name, round(len(sound) / RATE, 1), "s, lauteste Stelle", round(float(np.abs(sound).max()), 2))
