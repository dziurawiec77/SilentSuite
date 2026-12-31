"""Independent streaming interop model, using test-only keys. Does not run Kotlin."""
import hashlib
import os
import struct
import tempfile
from pathlib import Path
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.exceptions import InvalidTag

BLOCK = 256 * 1024
HEADER = b'SPBK\x01' + os.urandom(16)
MARKER = b'PRIVATE_SYNTHETIC_DATA_DO_NOT_LOG'
PASSWORD = b'fixture password 456'
TOTAL = 32 * 1024 * 1024 + 19

def cipher(password):
    return AESGCM(hashlib.pbkdf2_hmac('sha256', password, HEADER[5:], 600_000, 32))

def parameters(index, length):
    return struct.pack('>IQ',0x53504331,index), HEADER + struct.pack('>QI',index,length)

def encode(path):
    aes = cipher(PASSWORD)
    hashed = hashlib.sha256()
    remaining = TOTAL
    with path.open('wb') as out:
        out.write(HEADER)
        index = 0
        while True:
            n = min(remaining, BLOCK)
            plain = (MARKER + os.urandom(n))[:n]
            hashed.update(plain)
            iv, aad = parameters(index,n)
            out.write(struct.pack('>I',n))
            out.write(aes.encrypt(iv,plain,aad))
            if not n:
                return hashed.digest()
            remaining -= n
            index += 1

def verify(path, aes):
    hashed = hashlib.sha256()
    with path.open('rb') as source:
        if source.read(len(HEADER)) != HEADER:
            raise ValueError()
        index = 0
        short = False
        while True:
            n, = struct.unpack('>I',source.read(4))
            if n > BLOCK or (short and n):
                raise ValueError()
            data = source.read(n+16)
            iv, aad = parameters(index,n)
            hashed.update(aes.decrypt(iv,data,aad))
            if not n:
                if source.read(1):
                    raise ValueError()
                return hashed.digest()
            short = n < BLOCK
            index += 1

def reject(path, aes):
    try:
        verify(path,aes)
    except (InvalidTag, ValueError, struct.error):
        return
    raise AssertionError('Expected validation failure')

with tempfile.TemporaryDirectory() as work:
    path = Path(work)/'fixture.spbackup'
    expected = encode(path)
    aes = cipher(PASSWORD)
    assert verify(path,aes)==expected
    with path.open('rb') as test:
        tail=b''
        while part := test.read(BLOCK):
            assert MARKER not in tail+part
            tail=part[-len(MARKER):]
    print('Independent SPBK frame model, 32 MiB + 19, hash and no marker in ciphertext: PASS')
    reject(path,cipher(b'incorrect password'))
    for position in [len(HEADER)+22, 6*BLOCK, path.stat().st_size-1]:
        with path.open('r+b') as out:
            out.seek(position)
            original=out.read(1)
            out.seek(position)
            out.write(bytes([original[0]^1]))
        reject(path,aes)
        with path.open('r+b') as out:
            out.seek(position)
            out.write(original)
    with path.open('ab') as out:
        out.write(b'X')
    reject(path,aes)
    with path.open('r+b') as out:
        out.truncate(path.stat().st_size-21)
    reject(path,aes)
    print('Wrong password, first/middle/end changes, appended byte and missing terminal rejected: PASS')
