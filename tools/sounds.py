"""Makes the hit sounds of SkyTrack from scratch (numpy only) and writes them as .ogg with ffmpeg.
Usage: python3 tools/sounds.py [output directory for a .wav demo]"""
import json, os, subprocess, sys
import numpy as np

SR = 44100
ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'src', 'main', 'resources', 'assets', 'skytrack')
rng = np.random.default_rng(7)

def t(ms): return np.arange(int(SR * ms / 1000)) / SR
def env(x, decay, attack=0.7):
    """Short attack, exponential decay (both in ms)."""
    return np.minimum(1, x * 1000 / attack) * np.exp(-x * 1000 / decay)
def sweep(ms, f0, f1, decay, bend=20, shape='sine', attack=0.7):
    x = t(ms); f = f1 + (f0 - f1) * np.exp(-x * 1000 / bend); p = 2 * np.pi * np.cumsum(f) / SR
    w = {'sine': np.sin(p), 'square': np.tanh(6 * np.sin(p)), 'saw': 2 * ((p / 2 / np.pi) % 1) - 1, 'tri': 2 / np.pi * np.arcsin(np.sin(p))}[shape]
    return w * env(x, decay, attack)
def band(x, lo, hi):
    s = np.fft.rfft(x); f = np.fft.rfftfreq(len(x), 1 / SR)
    return np.fft.irfft(s / (1 + (lo / np.maximum(f, 1)) ** 4) / (1 + (f / hi) ** 4), len(x))
def noise(ms, lo, hi, decay, attack=0.3):
    x = t(ms); n = band(rng.standard_normal(len(x)), lo, hi); return n / (np.abs(n).max() + 1e-9) * env(x, decay, attack)
def modes(ms, base, ratios, decay, amps=None):
    x = t(ms); out = np.zeros(len(x))
    for i, r in enumerate(ratios):
        a = amps[i] if amps else 1 / (1 + i * .7)
        out += a * np.sin(2 * np.pi * base * r * x + i) * env(x, decay / (1 + .55 * i), .5)
    return out
def fm(ms, f, ratio, depth, decay):
    x = t(ms); return np.sin(2 * np.pi * f * x + depth * np.exp(-x * 1000 / (decay * .5)) * np.sin(2 * np.pi * f * ratio * x)) * env(x, decay)
def mix(ms, *parts):
    out = np.zeros(int(SR * ms / 1000))
    for at, gain, x in parts:
        i = int(SR * at / 1000); n = min(len(x), len(out) - i); out[i:i + n] += gain * x[:n]
    return out
def room(x, amount, ms=130):
    """A small, soft room so that the sound does not end dead."""
    tail = noise(ms, 500, 6000, ms / 3.5, 6); y = np.convolve(x, tail)[:len(x)]
    return x + amount * y / (np.abs(y).max() + 1e-9) * np.abs(x).max()
def crush(x, bits, hold):
    y = np.repeat(x[::hold], hold)[:len(x)]; q = 2 ** (bits - 1); return np.round(y * q) / q

GLASS = [1, 2.76, 5.4, 8.93]; METAL = [1, 1.47, 2.09, 2.56, 3.93, 5.1]

def pulse(kind, v):
    k = 1 + .05 * (v - 1)
    if kind == 'hit': return mix(90, (0, .55, noise(14, 3500, 11000, 2.5)), (0, .8, sweep(80, 2300 * k, 1150 * k, 13, 9)), (0, .45, sweep(80, 420, 190, 16, 10)))
    if kind == 'crit': return room(mix(330, (0, .6, noise(20, 3000, 12000, 4)), (0, .6, sweep(90, 520, 160, 26, 12)),
        (4, .55, fm(300, 1568, 1.41, 2.4, 60)), (48, .6, fm(270, 2349, 1.41, 1.8, 75))), .16)
    return room(mix(620, (0, .5, noise(40, 1500, 9000, 9)), (0, 1.0, sweep(320, 210, 48, 85, 26)), (0, .3, sweep(120, 900, 120, 30, 14, 'saw')),
        (30, .42, fm(300, 784, 2.0, 2.2, 90)), (95, .42, fm(300, 1175, 2.0, 1.9, 100)), (160, .46, fm(420, 1568, 2.0, 1.6, 130))), .22)

def crystal(kind, v):
    k = [1, 1.122, .944][v]
    if kind == 'hit': return room(mix(170, (0, .25, noise(8, 5000, 14000, 1.5)), (0, .8, modes(160, 1760 * k, GLASS, 34))), .12)
    if kind == 'crit': return room(mix(480, (0, .3, noise(12, 5000, 14000, 2)), (0, .6, modes(400, 1319, GLASS, 80)), (45, .6, modes(400, 1976, GLASS, 90)), (90, .5, modes(380, 2637, GLASS, 100))), .22)
    parts = [(0, .8, sweep(220, 260, 70, 55, 20)), (0, .7, noise(130, 3500, 14000, 28)), (0, .55, modes(500, 988, GLASS, 120))]
    parts += [(float(rng.uniform(20, 260)), float(rng.uniform(.08, .26)), modes(220, float(rng.choice([1976, 2349, 2637, 2960, 3520, 3951])), GLASS, 38)) for _ in range(14)]
    return room(mix(760, *parts), .25)

def retro(kind, v):
    k = [1, 1.06, .94][v]
    if kind == 'hit': return crush(mix(80, (0, .7, sweep(70, 1500 * k, 620 * k, 20, 12, 'square'))), 5, 3)
    if kind == 'crit': return crush(mix(260, (0, .6, sweep(45, 900, 1300, 60, 20, 'square')), (42, .6, sweep(45, 1200, 1750, 60, 20, 'square')), (84, .65, sweep(170, 1800, 2400, 55, 20, 'square'))), 5, 3)
    boom = mix(560, (0, .8, crush(noise(420, 80, 5200, 95), 4, 9)), (0, .6, sweep(300, 700, 60, 90, 45, 'square')),
        *[(90 + 48 * i, .34, sweep(70, f, f, 40, 9, 'square')) for i, f in enumerate([523, 659, 784, 1047, 1319])])
    return crush(boom, 6, 3)

def punch(kind, v):
    k = [1, 1.1, .92][v]
    if kind == 'hit': return mix(130, (0, .9, sweep(120, 330 * k, 95 * k, 26, 9)), (0, .65, noise(45, 500, 4200, 9)), (0, .25, noise(8, 4000, 12000, 1.6)))
    if kind == 'crit': return room(mix(380, (0, 1, sweep(200, 420, 80, 42, 12)), (0, .7, noise(70, 700, 6500, 14)), (2, .42, modes(340, 830, METAL, 75))), .18)
    parts = [(0, 1.2, sweep(480, 190, 38, 120, 30)), (0, .8, noise(160, 300, 3500, 34))]
    parts += [(float(p), .5, noise(26, 900, 5200, 5)) for p in (0, 22, 39, 61, 92)] + [(6, .3, modes(420, 415, METAL, 120))]
    return room(np.tanh(1.5 * mix(620, *parts)), .2)

def laser(kind, v):
    k = [1, 1.09, .92][v]
    if kind == 'hit': return band(mix(110, (0, .7, sweep(100, 4200 * k, 520 * k, 24, 17, 'saw')), (0, .3, sweep(100, 2100 * k, 260 * k, 26, 17, 'square'))), 200, 7500)
    if kind == 'crit': return room(band(mix(330, (0, .6, sweep(130, 5200, 700, 36, 26, 'saw')), (60, .7, sweep(230, 6400, 420, 62, 42, 'saw')), (60, .3, fm(230, 1400, 2.7, 3, 60))), 200, 8500), .16)
    x = t(600); wob = 1 + .35 * np.sin(2 * np.pi * 31 * x)
    return room(np.tanh(1.3 * band(mix(600, (0, .8, sweep(560, 3200, 70, 130, 75, 'saw')), (0, .9, sweep(420, 260, 42, 110, 35)), (0, .4, noise(240, 1200, 8000, 45))) * wob, 35, 8500)), .22)

def bubble(kind, v):
    k = [1, 1.16, .88][v]
    def pop(f, d=20): x = t(90); return np.sin(2 * np.pi * np.cumsum(f * (1 + 1.7 * x * 1000 / 45)) / SR) * env(x, d, 1.2)
    if kind == 'hit': return mix(100, (0, .9, pop(520 * k)), (0, .18, noise(6, 2500, 9000, 1.2)))
    if kind == 'crit': return room(mix(280, (0, .7, pop(520)), (48, .75, pop(780)), (96, .85, pop(1170, 28))), .14)
    return room(mix(620, (0, .9, sweep(260, 240, 60, 65, 25)), *[(18 + 38 * i, .62 - .03 * i, pop(f, 26)) for i, f in enumerate([392, 494, 587, 784, 988, 1175, 1568])]), .2)

PACKS = {'pulse': pulse, 'crystal': crystal, 'retro': retro, 'punch': punch, 'laser': laser, 'bubble': bubble}
LEVEL = {'hit': .15, 'crit': .19, 'kill': .24}   # loudest 50 ms

def finish(x, kind):
    n = int(SR * .012); x = x - x.mean(); x[-n:] *= np.linspace(1, 0, n)
    w = min(len(x), int(SR * .05)); loud = np.sqrt(np.convolve(x * x, np.ones(w) / w, 'valid').max())
    x = x * LEVEL[kind] / loud; peak = np.abs(x).max()
    return x if peak < .85 else np.tanh(x / peak * 1.25) / np.tanh(1.25) * .85

def main():
    os.makedirs(os.path.join(ROOT, 'sounds', 'hit'), exist_ok=True); index = {}; demo = []
    for name, make in PACKS.items():
        for kind in ('hit', 'crit', 'kill'):
            files = []
            for v in range(3 if kind == 'hit' else 1):
                x = finish(make(kind, v), kind); file = f'{name}_{kind}{v if kind == "hit" else ""}'
                raw = (np.clip(x, -1, 1) * 32767).astype('<i2').tobytes()
                subprocess.run(['ffmpeg', '-v', 'error', '-y', '-f', 's16le', '-ar', str(SR), '-ac', '1', '-i', '-', '-map_metadata', '-1', '-c:a', 'libvorbis', '-q:a', '5',
                                os.path.join(ROOT, 'sounds', 'hit', file + '.ogg')], input=raw, check=True)
                files.append({'name': f'skytrack:hit/{file}', 'preload': True}); demo.append((name, kind, x))
            index[f'hit.{name}.{kind}'] = {'sounds': files}
    json.dump(index, open(os.path.join(ROOT, 'sounds.json'), 'w'), indent=2)
    if len(sys.argv) > 1:
        import wave
        for pack in PACKS:
            own = {}
            for n, kind, x in demo:
                if n == pack: own.setdefault(kind, []).append(x)
            seq = []; gap = lambda s: np.zeros(int(SR * s))
            for i in range(3): seq += [own['hit'][i], gap(.3)]
            seq += [own['crit'][0], gap(.4), own['kill'][0], gap(.6)]
            with wave.open(os.path.join(sys.argv[1], f'{pack}.wav'), 'wb') as w:
                w.setnchannels(1); w.setsampwidth(2); w.setframerate(SR); w.writeframes((np.concatenate(seq) * 32767).astype('<i2').tobytes())
    for n, kind, x in demo:
        s = np.abs(np.fft.rfft(x)); f = np.fft.rfftfreq(len(x), 1 / SR)
        print(f'{n:8}{kind:5} {len(x) / SR * 1000:4.0f} ms  peak {np.abs(x).max():.2f}  center {(f * s).sum() / s.sum():5.0f} Hz')

if __name__ == '__main__':
    main()
