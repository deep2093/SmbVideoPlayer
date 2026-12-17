"""Writes app/src/main/assets/yunet_2023mar.f32 from OpenCV Zoo's YuNet model (MIT, Shiqi Yu).

    python tools/yunet/export_weights.py face_detection_yunet_2023mar.onnx app/src/main/assets/yunet_2023mar.f32

The model: https://github.com/opencv/opencv_zoo/tree/main/models/face_detection_yunet
The file holds the numbers of every convolution (its weights, then its biases) as little-endian 32-bit floats, in the
order FaceFinder.kt reads them. The branch for eyes, nose and mouth is left out: the app only asks where a face is.
"""
import hashlib
import struct
import sys

SHA256 = "8f2383e4dd3cfbb4553ea8718107fc0423210dc964f9f4280604804ed2552fa4"


def varint(data, at):
    value = shift = 0
    while True:
        byte = data[at]
        at += 1
        value |= (byte & 127) << shift
        shift += 7
        if byte < 128:
            return value, at


def fields(data):
    """The (number, value) pairs of one protobuf message."""
    at = 0
    while at < len(data):
        key, at = varint(data, at)
        kind = key & 7
        if kind == 0:
            value, at = varint(data, at)
        else:
            size = {1: 8, 5: 4}.get(kind)
            if size is None:
                size, at = varint(data, at)
            value = data[at:at + size]
            at += size
        yield key >> 3, value


def main(model, target):
    data = open(model, "rb").read()
    if hashlib.sha256(data).hexdigest() != SHA256:
        sys.exit("Not the 2023mar model this was written for")
    graph = next(value for number, value in fields(data) if number == 7)
    tensors, convolutions = {}, []
    for number, value in fields(graph):
        if number == 5:
            parts = dict(fields(value))
            tensors[parts[8].decode()] = parts[9]
        elif number == 1:
            node = list(fields(value))
            if (4, b"Conv") in node:
                convolutions.append([v.decode() for n, v in node if n == 1][1:])
    # 14 units of two and the first convolution, then a class, a box and a sureness branch for each of three sizes.
    wanted = convolutions[:-6]
    assert len(wanted) == 1 + 2 * 14 + 2 * 9 and all("kps" in names[0] for names in convolutions[-6:])
    with open(target, "wb") as out:
        for names in wanted:
            for name in names:
                out.write(tensors[name])
    print(sum(len(tensors[name]) for names in wanted for name in names) // 4, "numbers")


main(sys.argv[1], sys.argv[2])
