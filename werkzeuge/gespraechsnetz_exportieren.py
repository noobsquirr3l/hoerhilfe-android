"""Macht aus einem Netz mit Rückblick, Bordcomputer und Schnellspur (eigene-stimme-entfernen-3) das Netz für die Versuchs-App.

    cd eigene-stimme-entfernen-3 && python <hier>/gespraechsnetz_exportieren.py <stand.pt> <ziel.onnx> <skala.bin>

Rückblick und Schnellspur stecken mit im Netz, der Aufrufer reicht nur „past“ weiter. Was der Bordcomputer zweimal je Sekunde meldet („board“,
8 Zahlen, mit Nachbar 527), rechnet VoiceBoard.kt aus „heard“, dem Ton bei 16 kHz, und „loudness“, der Lautstärke je Tonhöhe. skala.bin: Vergleichswerte für „klingt nach dem Träger“.
"""
import math
import os
import sys

import numpy as np
import torch
from torch.nn.functional import conv1d, pad

sys.path.insert(0, os.getcwd())
sys.path.append(os.path.dirname(os.path.abspath(__file__)))
import stimme_entfernen_exportieren as simple  # noqa: E402

HOP, BINS, OLDER, SECOND, SHORT, LONG, FRAME = 160, 161, 6, 100, 40, 229, 640
PAST = OLDER * 2 * HOP + 3 * SECOND + 2  # ältere Häppchen, Pegel, Tonhöhen und deren Merker der letzten Sekunde, beide Uhren
EVERY, LATE = 50, 10  # Takt und Verspätung der Berichte, wie in beifahrer_eingang.py
AGED = SECOND + EVERY + LATE  # so weit schaut meldealter.py zurück
AGES = 1 + 3 * AGED
BOARD, GUEST = 8, 1 + 192 + 2 * (1 + BINS) + 2  # Berichte; Abdruck des Nachbarn, beide Klangfarben, wann beide zuletzt sicher zu hören waren


class Live(simple.Live):
    def __init__(self, net, ratio=3):
        simple.STEP, simple.WINDOW = HOP * ratio, 2 * HOP * ratio
        super().__init__(net, BINS, ratio)
        self.step = HOP * ratio
        self.past = PAST + (AGES if net.age is not None else 0)
        self.board = BOARD + (GUEST if net.guest is not None else 0)
        assert net.guest is None or net.age is not None
        self.register_buffer("back", torch.arange(AGED + 1, dtype=torch.float32) - AGED)
        double = lambda *size: torch.arange(*size, dtype=torch.float64)
        keep = lambda name, value: self.register_buffer(name, value.float().contiguous())
        angle = 2 * math.pi * double(2 * HOP)[:, None] * double(BINS)[None] / (2 * HOP)
        weight = torch.full((BINS,), 2.0, dtype=torch.float64)
        weight[0] = weight[-1] = 1
        window = torch.hann_window(2 * HOP, dtype=torch.float64).sqrt()
        keep("low_window", window)
        keep("low_cosine", angle.cos()), keep("low_sine", -angle.sin())
        keep("low_back_cosine", (angle.cos() * weight / (2 * HOP)).T), keep("low_back_sine", (-angle.sin() * weight / (2 * HOP)).T)
        rise = torch.ones(8 * HOP, dtype=torch.float64)
        rise[:4 * HOP] = torch.sin(torch.linspace(0, torch.pi / 2, 4 * HOP, dtype=torch.float64)) ** 2
        angle = 2 * math.pi * double(8 * HOP)[:, None] * double(1, 161)[None] / (8 * HOP)
        keep("look_cosine", angle.cos() * rise[:, None]), keep("look_sine", -angle.sin() * rise[:, None])
        taper = torch.hann_window(FRAME, dtype=torch.float64)
        decline = torch.fft.irfft(torch.fft.rfft(taper, 2048).abs().square(), 2048)[:LONG]
        keep("taper", taper), keep("decline", decline[0] / decline)
        keep("unfold", 1 / window[HOP:HOP + HOP - SHORT] ** 2)
        self.register_buffer("steps", torch.arange(2 * HOP))

    def fast_lane(self, real, imaginary, sound, newest, levels, tones, voices, clocks):
        """Wie schnellspur.fast_lane, für ein einzelnes Häppchen. sound: die letzten 800 fertigen Werte."""
        recent = torch.cat([sound, newest[:, HOP:2 * HOP - SHORT] * self.unfold], 1)
        frame = recent[:, -FRAME:]
        tapered = (frame - frame.mean(1, keepdim=True)) * self.taper
        alike = conv1d(pad(tapered, (0, LONG - 1))[None], tapered[None])[0]
        height, lag = alike[:, SHORT:].max(1, keepdim=True)
        lag = lag + SHORT
        height = (height / alike[:, :1].clamp_min(1e-9) * self.decline[lag[0]][None]).clamp(0, 1)
        voiced = ((height > 0.5) & (lag > SHORT)).float()
        earlier = recent[:, (4 * HOP - lag[0]) + self.steps] * self.low_window
        a, b = earlier @ self.low_cosine, earlier @ self.low_sine
        both, across = real * a + imaginary * b, imaginary * a - real * b
        size = (both * both + across * across).sqrt()
        beat = both / size.clamp_min(1e-9) * (size > 1e-7).float() * height * voiced
        level = 5 / math.log(10) * frame[:, -2 * HOP:].square().mean(1, keepdim=True).clamp_min(1e-9).log()
        octave = (16000 / lag.float() / 150).log() / math.log(2) * voiced
        there = (levels != 0).float()
        usual = levels.sum(1, keepdim=True) / there.sum(1, keepdim=True).clamp_min(1)
        pitch = tones.sum(1, keepdim=True) / voices.sum(1, keepdim=True).clamp_min(1)
        jump = (level + 4.5 - usual) * (there.sum(1, keepdim=True) > 0.5).float()
        active = ((level + 4.5 > usual - 1) & (level > -4)).float()
        clocks = torch.cat([(clocks[:, :1] + 1) * active, (clocks[:, 1:] + 1) * (1 - active)], 1)
        numbers = torch.cat([jump.clamp(-2, 2), voiced, octave, height * voiced,
                             ((octave - pitch) * voiced * (voices.sum(1, keepdim=True) > 0.5).float()).clamp(-1, 1),
                             torch.tanh(clocks[:, :1] / 200), torch.tanh(clocks[:, 1:] / 100)], 1)
        return torch.cat([5 * numbers, beat], 1), [torch.cat([levels[:, 1:], level + 4.5], 1), torch.cat([tones[:, 1:], octave], 1),
                                                   torch.cat([voices[:, 1:], voiced], 1), clocks]

    def ages(self, lane, known, past):
        """Wie meldealter.ages, für ein einzelnes Häppchen. lane: Schnellspur, schon mal 5."""
        now, old = past[:, :1], past[:, 1:].reshape(3, AGED)
        voiced = lane[:, 1:2] / 5
        whole = torch.cat([old, torch.cat([(lane[:, 5:6] > 0).float(), voiced, lane[:, 2:3] / 5 * voiced], 0)], 1)  # redet, Tonhöhe da, Tonhöhe
        end, time = ((now - LATE) / EVERY).floor() * EVERY, now + self.back[None]
        total = lambda chosen: (whole * chosen.float()).sum(1)[None]
        judged, since = total((time >= end - SECOND) & (time < end)), total(time >= end)
        newest = total(time > now - 15)
        age = now + 1 - end
        comparable = ((judged[:, 1:2] > 5) & (newest[:, 1:2] > 5)).float()
        apart = (newest[:, 2:] / newest[:, 1:2].clamp_min(1) - judged[:, 2:] / judged[:, 1:2].clamp_min(1)).abs().clamp_max(1)
        values = torch.cat([age / (EVERY + LATE), judged[:, :1] / SECOND, 1 - since[:, :1] / age, comparable, apart * comparable], 1)
        return values * known * (end > SECOND).float(), torch.cat([now + 1, whole[:, 1:].reshape(1, 3 * AGED)], 1)

    def forward(self, sound, voice, before, overlap, memory, board, past):
        frame = torch.cat([before, sound], 1) * self.window
        real, imaginary = frame @ self.cosine, frame @ self.sine
        size = (real * real + imaginary * imaginary + 1e-20).sqrt().clamp_min(1e-5)
        press = size ** -0.7
        # Dasselbe Häppchen bei 16 kHz, dazu die sechs davor: überlappend aneinandergelegt ergeben sie wieder den Ton.
        newest = (real @ self.low_back_cosine + imaginary @ self.low_back_sine) * self.low_window
        pieces = torch.cat([past[:, :OLDER * 2 * HOP], newest], 1).reshape(OLDER + 1, 2 * HOP)
        joined = (pad(pieces[:, :HOP], (0, 0, 0, 1)) + pad(pieces[:, HOP:], (0, 0, 1, 0))).reshape(1, 8 * HOP)
        a, b = joined @ self.look_cosine, joined @ self.look_sine
        view = (a * a + b * b + 1e-20).sqrt().clamp_min(1e-5)
        lane, kept = self.fast_lane(real, imaginary, joined[:, 2 * HOP:7 * HOP], newest, *past[:, OLDER * 2 * HOP:PAST].split((SECOND, SECOND, SECOND, 2), 1))
        net = self.net
        values = net.entry[0](torch.cat([real * press, imaginary * press, size.log() / 5], 1)) + net.look(torch.cat([view ** 0.3, view.log() / 5], 1))
        values = values + net.seat(5 * board[:, :2]) + net.board(5 * board[:, 2:BOARD] * net.allowed) + net.lane(lane)
        if net.age is not None:
            old, aged = self.ages(lane, board[:, :1], past[:, PAST:])
            values = values + net.age(5 * old)
            kept = [*kept, aged]
        steering = net.voice(voice * voice.shape[-1] ** 0.5)
        extra = []
        if net.guest is not None:  # wie nachbar.py; der Ton-Thread rechnet nur aus, wie lange beides her ist
            who, colours, when = board[:, BOARD:].split((1 + 192, GUEST - 2 - 193, 2), 1)
            fresh = (when > 0).float() / (1 + (past[:, PAST:PAST + 1] - when).clamp_min(0) / 200)
            values = values + net.colour(torch.cat([colours, fresh], 1))
            steering = steering + net.guest(torch.cat([who[:, :1], who[:, 1:] * 192 ** 0.5], 1))
            extra = [(real * real + imaginary * imaginary).clamp_min(1e-10).log()]
        voice = steering
        values = net.entry[1](values)[:, None]
        memories = []
        for number, (steer, layer) in enumerate(zip(net.steer, net.memory)):
            output, last = layer(steer(values, voice), memory[number:number + 1])
            values = values + output
            memories.append(last)
        mask = net.exit(net.steer[-1](values, voice))[:, 0]
        mask_real, mask_imaginary = 1 + mask[:, :BINS], mask[:, BINS:]
        high = (mask_real ** 2 + mask_imaginary ** 2 + 1e-20).sqrt()[:, 80:].mean(1, keepdim=True).clamp_max(1.0)
        rest = mask_real - high
        new_real, new_imaginary = real * rest - imaginary * mask_imaginary, real * mask_imaginary + imaginary * rest
        result = (frame * high + new_real @ self.back_cosine + new_imaginary @ self.back_sine) * self.window
        return (overlap + result[:, :self.step], sound, result[:, self.step:], torch.cat(memories),
                torch.cat([pieces[1:].reshape(1, OLDER * 2 * HOP), *kept], 1), joined[:, 6 * HOP:7 * HOP], *extra)


NAMES_IN = ["sound", "voice", "before", "overlap", "memory", "board", "past"]
NAMES_OUT = ["cleaned", "next_before", "next_overlap", "next_memory", "next_past", "heard"]


def empty(ratio=3, past=PAST, board=BOARD):
    zeros = torch.zeros
    return [zeros(1, HOP * ratio), zeros(1, 192), zeros(1, HOP * ratio), zeros(1, HOP * ratio), zeros(2, 1, 256), zeros(1, board), zeros(1, past)]


def main():
    from training import network
    state, target, scale = sys.argv[1:]
    net = network()
    net.load_state_dict(torch.load(state, map_location="cpu", weights_only=True)["netz"])
    live = Live(net).eval()
    torch.onnx.export(live, tuple(empty(3, live.past, live.board)), target, opset_version=17, dynamo=False, input_names=NAMES_IN, output_names=NAMES_OUT + (["loudness"] if net.guest is not None else []))
    np.concatenate([net.middle.numpy().ravel(), net.spread.numpy().ravel(), net.top.numpy().ravel()]).astype("<f4").tofile(scale)


if __name__ == "__main__":
    main()
