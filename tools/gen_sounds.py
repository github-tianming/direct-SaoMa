"""生成轮盘反馈音效（短 WAV，SoundPool 预加载）。

用法：python tools/gen_sounds.py
输出：app/src/main/res/raw/{tick,snap,expand,launch}.wav（44.1kHz / 16-bit / 单声道）
纯标准库实现，不依赖第三方包。
"""
import math
import os
import random
import struct
import wave

SR = 44100


def write_wav(path, samples):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    peak = max(1e-9, max(abs(s) for s in samples))
    # 统一归一到 0.85 峰值，避免削波
    scale = 0.85 / peak
    data = b"".join(struct.pack("<h", int(max(-1.0, min(1.0, s * scale)) * 32767)) for s in samples)
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(data)


def env_ad(t, dur, attack=0.004, decay=6.0):
    if t < 0 or t > dur:
        return 0.0
    a = min(1.0, t / attack) if attack > 0 else 1.0
    return a * math.exp(-decay * (t / dur))


def tick():
    dur = 0.022
    out = []
    for i in range(int(SR * dur)):
        t = i / SR
        s = math.sin(2 * math.pi * 2400 * t) * 0.8 + math.sin(2 * math.pi * 4800 * t) * 0.2
        out.append(s * env_ad(t, dur, 0.002, 7.0))
    return out


def snap():
    dur = 0.11
    out = []
    for i in range(int(SR * dur)):
        t = i / SR
        # 双音上行：1500Hz → 2250Hz（在 55ms 处切换）
        f = 1500.0 if t < 0.055 else 2250.0
        s = math.sin(2 * math.pi * f * t) * 0.75 + math.sin(2 * math.pi * f * 2 * t) * 0.25
        out.append(s * env_ad(t, dur, 0.003, 5.0))
    return out


def launch():
    dur = 0.16
    out = []
    for i in range(int(SR * dur)):
        t = i / SR
        s = (
            math.sin(2 * math.pi * 1760 * t) * 0.6
            + math.sin(2 * math.pi * 2640 * t) * 0.3
            + math.sin(2 * math.pi * 3520 * t) * 0.1
        )
        out.append(s * env_ad(t, dur, 0.003, 5.5))
    return out


def expand():
    # 噪声低通 + 先升后降包络，模拟 whoosh
    dur = 0.18
    random.seed(7)
    out = []
    prev = 0.0
    for i in range(int(SR * dur)):
        t = i / SR
        x = random.uniform(-1.0, 1.0)
        prev = prev * 0.82 + x * 0.18  # 一阶低通
        shape = math.sin(math.pi * min(1.0, t / dur)) ** 1.5
        out.append(prev * shape)
    return out


def main():
    root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    raw = os.path.join(root, "app", "src", "main", "res", "raw")
    for name, fn in (("tick", tick), ("snap", snap), ("expand", expand), ("launch", launch)):
        path = os.path.join(raw, name + ".wav")
        samples = fn()
        write_wav(path, samples)
        print(f"{name}.wav  {len(samples)} samples  {os.path.getsize(path)} bytes")


if __name__ == "__main__":
    main()
