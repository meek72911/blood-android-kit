"""Check one fresh synthetic JVM backup using the Python cryptography library."""
import hashlib
import pathlib
import sys
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

data = pathlib.Path(sys.argv[1]).read_bytes()
key = hashlib.pbkdf2_hmac("sha256", b"fixture only test password", data[4:20], 600000, 32)
plain = AESGCM(key).decrypt(data[20:32], data[32:], data[:32])
metadata = b"Synthetic-2026.txt"
if data[:4] != b"BSB\x01" or plain != (
    len(metadata).to_bytes(4, "big") + metadata + b"Synthetic payload, no user data"
):
    raise ValueError("unexpected fixture")
print("PASS Java to Python synthetic backup interoperability")
