import struct
import zlib


class EmptyFrame(ValueError):
    pass


def paeth(left, above, corner):
    prediction = left + above - corner
    distances = (abs(prediction - left), abs(prediction - above), abs(prediction - corner))
    return (left, above, corner)[distances.index(min(distances))]


def validate_png(data, expected=(422, 514)):
    if data[:8] != b'\x89PNG\r\n\x1a\n':
        raise ValueError('not a PNG')
    chunks = []
    header = None
    offset = 8
    ended = False
    while offset + 12 <= len(data):
        length = struct.unpack('>I', data[offset:offset + 4])[0]
        kind = data[offset + 4:offset + 8]
        end = offset + 8 + length
        if end + 4 > len(data):
            raise ValueError('truncated PNG chunk')
        payload = data[offset + 8:end]
        checksum = struct.unpack('>I', data[end:end + 4])[0]
        if zlib.crc32(kind + payload) != checksum:
            raise ValueError('PNG checksum mismatch')
        if kind == b'IHDR':
            header = struct.unpack('>IIBBBBB', payload)
        elif kind == b'IDAT':
            chunks.append(payload)
        elif kind == b'IEND':
            ended = True
            break
        offset = end + 4
    if header is None or not ended:
        raise ValueError('incomplete PNG')
    width, height, depth, color, compression, filtering, interlace = header
    if (width, height) != expected:
        raise ValueError(f'expected {expected}, got {(width, height)}; do not resize')
    if depth != 8 or color not in (2, 6) or (compression, filtering, interlace) != (0, 0, 0):
        raise ValueError('expected native 8-bit RGB/RGBA PNG')
    channels = 3 if color == 2 else 4
    stride = width * channels
    decoder = zlib.decompressobj()
    raw = decoder.decompress(b''.join(chunks), height * (stride + 1) + 1)
    if len(raw) != height * (stride + 1) or not decoder.eof:
        raise ValueError('incorrect PNG pixel length')
    previous = bytearray(stride)
    visible = 0
    for y in range(height):
        start = y * (stride + 1)
        method = raw[start]
        if method > 4:
            raise ValueError('unknown PNG row filter')
        row = bytearray(raw[start + 1:start + 1 + stride])
        for index in range(stride):
            left = row[index - channels] if index >= channels else 0
            above = previous[index]
            corner = previous[index - channels] if index >= channels else 0
            prediction = (0, left, above, (left + above) // 2, paeth(left, above, corner))[method]
            row[index] = (row[index] + prediction) & 255
        for index in range(0, stride, channels):
            opaque = channels == 3 or row[index + 3] > 0
            if opaque and max(row[index:index + 3]) > 24:
                visible += 1
        previous = row
    if visible < 64:
        raise EmptyFrame('black/empty frame; wait for the first UI frame, not another app launch')
    return width, height
