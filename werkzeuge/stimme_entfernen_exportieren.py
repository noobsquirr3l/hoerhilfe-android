"""Macht aus einem trainierten Stand von `eigene-stimme-entfernen` das Netz für die App (stimme_entfernen.onnx).

    python stimme_entfernen_exportieren.py <Ordner mit modell.py> <stand.pt> <ziel.onnx>

Das Netz wurde bei 16 kHz trainiert, die App rechnet mit 48 kHz. Ein Fenster von 20 ms hat bei beiden denselben Abstand der
Frequenzen (50 Hz), deshalb rechnet das Netz einfach mit den unteren 161; was darüber liegt (ab 8 kHz), wird so stark leiser
wie der Bereich von 4 bis 8 kHz. Umrechnen auf 16 kHz und zurück entfällt damit. Verzögerung: ein Häppchen, 10 ms.
"""
import math
import sys

import torch
from torch import nn

STEP, WINDOW = 480, 960


class Live(nn.Module):
    """Ein Häppchen von 10 ms hinein, eines heraus; das Gedächtnis reicht der Aufrufer weiter."""

    def __init__(self, net, bins, ratio):
        super().__init__()
        self.net, self.bins = net, bins
        time, bin_number = torch.arange(WINDOW, dtype=torch.float64), torch.arange(bins, dtype=torch.float64)
        angle = 2 * math.pi * time[:, None] * bin_number[None] / WINDOW
        weight = torch.full((bins,), 2.0, dtype=torch.float64)
        weight[0] = 1
        self.register_buffer("window", torch.hann_window(WINDOW, dtype=torch.float64).sqrt().float())
        self.register_buffer("cosine", (angle.cos() / ratio).float())
        self.register_buffer("sine", (-angle.sin() / ratio).float())
        self.register_buffer("back_cosine", (angle.cos() * weight * ratio / WINDOW).float().T.contiguous())
        self.register_buffer("back_sine", (-angle.sin() * weight * ratio / WINDOW).float().T.contiguous())

    def forward(self, sound, voice, before, overlap, memory):
        frame = torch.cat([before, sound], 1) * self.window
        real, imaginary = frame @ self.cosine, frame @ self.sine
        size = (real * real + imaginary * imaginary + 1e-20).sqrt().clamp_min(1e-5)
        press = size ** -0.7
        values = self.net.entry(torch.cat([real * press, imaginary * press, size.log() / 5], 1))[:, None]
        voice = self.net.voice(voice * voice.shape[-1] ** 0.5)
        memories = []
        for number, (steer, layer) in enumerate(zip(self.net.steer, self.net.memory)):
            output, last = layer(steer(values, voice), memory[number:number + 1])
            values = values + output
            memories.append(last)
        mask = self.net.exit(self.net.steer[-1](values, voice))[:, 0]
        mask_real, mask_imaginary = 1 + mask[:, :self.bins], mask[:, self.bins:]
        high = (mask_real ** 2 + mask_imaginary ** 2 + 1e-20).sqrt()[:, 80:].mean(1, keepdim=True).clamp_max(1.0)
        # Das ganze Fenster mal „high“, dazu unterhalb von 8 kHz der Unterschied zur eigentlichen Maske.
        rest = mask_real - high
        new_real, new_imaginary = real * rest - imaginary * mask_imaginary, real * mask_imaginary + imaginary * rest
        result = (frame * high + new_real @ self.back_cosine + new_imaginary @ self.back_sine) * self.window
        return overlap + result[:, :STEP], sound, result[:, STEP:], torch.cat(memories)


def main():
    folder, state, target = sys.argv[1:]
    sys.path.insert(0, folder)
    from modell import BINS, VoiceRemover
    net = VoiceRemover()
    net.load_state_dict(torch.load(state, map_location="cpu", weights_only=True)["netz"])
    live = Live(net, BINS, 3).eval()
    size, layers = net.settings["size"], net.settings["layers"]
    example = (torch.zeros(1, STEP), torch.zeros(1, 192), torch.zeros(1, STEP), torch.zeros(1, STEP), torch.zeros(layers, 1, size))
    torch.onnx.export(live, example, target, opset_version=17, dynamo=False,
                      input_names=["sound", "voice", "before", "overlap", "memory"],
                      output_names=["cleaned", "next_before", "next_overlap", "next_memory"])


if __name__ == "__main__":
    main()
