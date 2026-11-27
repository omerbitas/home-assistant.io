"""Prints the length and dominant frequency of a mono 16-bit WAV: python3 check_tone.py file.wav"""
import struct
import sys
import wave

w = wave.open(sys.argv[1])
rate, n = w.getframerate(), w.getnframes()
samples = struct.unpack("<%dh" % n, w.readframes(n))
second = samples[rate:2 * rate] if n > 2 * rate else samples
crossings = sum(1 for i in range(1, len(second)) if (second[i - 1] < 0) != (second[i] < 0))
print("%.1f %.0f" % (n / rate, crossings / 2 * rate / max(1, len(second))))
