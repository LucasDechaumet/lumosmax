"""Son du démarrage : le « Lumos » fourni (outils/lumos.mp3), renforcé et prolongé par une réverbération.
Usage (macOS) : python outils/son.py   (nécessite numpy). L'éclat tombe à HIT_IN_SOUND dans IntroScreen.kt."""
import os, subprocess, tempfile, wave
import numpy as np
HERE = os.path.dirname(os.path.abspath(__file__)); SR = 48000; TOTAL = 4.4
tmp = tempfile.mkdtemp(); src = tmp + '/in.wav'; out = tmp + '/out.wav'
subprocess.run(['afconvert', '-f', 'WAVE', '-d', f'LEI16@{SR}', '-c', '2', HERE + '/lumos.mp3', src], check=True)
w = wave.open(src); x = np.frombuffer(w.readframes(-1), '<i2').reshape(-1, 2) / 32768
n = int(TOTAL * SR); dry = np.zeros((n, 2)); dry[:len(x)] = x
fade = int(.35 * SR); dry[len(x) - fade:len(x)] *= np.linspace(1, 0, fade)[:, None]
# Grande salle : bruit décroissant, plus doux dans les aigus à mesure qu'il s'éteint
rng = np.random.default_rng(7); m = int(3.0 * SR); t = np.arange(m) / SR
ir = np.zeros((m, 2))
for lo, hi, decay in [(150, 700, 1.0), (700, 2500, .85), (2500, 7000, .5)]:
    f = np.fft.rfft(rng.standard_normal((m, 2)), axis=0); hz = np.fft.rfftfreq(m, 1 / SR)
    f[(hz < lo) | (hz > hi)] = 0
    ir += np.fft.irfft(f, m, axis=0) * np.exp(-t / decay * 3)[:, None]
ir[:int(.02 * SR)] = 0; ir /= np.sqrt((ir ** 2).sum(0))
size = 1 << int(np.ceil(np.log2(n + m)))
wet = np.fft.irfft(np.fft.rfft(dry, size, axis=0) * np.fft.rfft(ir, size, axis=0), size, axis=0)[:n]
y = dry + .55 * wet
y = np.tanh(y / np.abs(y).max() * 1.5); y *= .75 / np.abs(y).max()
end = int(.9 * SR); y[-end:] *= (np.cos(np.linspace(0, np.pi, end)) * .5 + .5)[:, None]
o = wave.open(out, 'wb'); o.setnchannels(2); o.setsampwidth(2); o.setframerate(SR); o.writeframes((y * 32767).astype('<i2').tobytes()); o.close()
subprocess.run(['afconvert', '-f', 'm4af', '-d', 'aac', '-b', '192000', out, HERE + '/../app/src/main/res/raw/intro.m4a'], check=True)
h = SR // 50; r = [20 * np.log10(np.sqrt((y[i:i + h] ** 2).mean()) + 1e-6) for i in range(0, n - h, h)]
print('maxi à', r.index(max(r)) * .02, 's ;', ' '.join(f'{v:.0f}' for v in r[::10]))
