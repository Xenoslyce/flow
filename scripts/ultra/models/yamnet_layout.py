"""Prints where each of YAMNet's 110 weight arrays sits in Google's yamnet.h5, in the order MoodNet reads them.

Usage: python3 yamnet_layout.py yamnet.h5 (from https://storage.googleapis.com/audioset/yamnet.h5, needs h5py).
The numbers go into MoodFile.OFFSETS; the file's SHA-256 goes into MoodFile.SHA256.
"""
import sys

import h5py

f = h5py.File(sys.argv[1], 'r')
names = []
for i in range(1, 15):
    L = f'layer{i}'
    parts = [('conv', 'kernel')] if i == 1 else [('depthwise_conv', 'depthwise_kernel'), ('pointwise_conv', 'kernel')]
    for part, kern in parts:
        names += [f'{L}/{part}/{L}/{part}/{kern}:0'] + [f'{L}/{part}/bn/{L}/{part}/bn/{p}:0' for p in ('beta', 'moving_mean', 'moving_variance')]
names += ['logits/logits/kernel:0', 'logits/logits/bias:0']
for name in names:
    dataset = f[name]
    assert dataset.dtype.str == '<f4' and dataset.chunks is None, name
print(len(names))
print(', '.join(str(f[n].id.get_offset()) for n in names))
