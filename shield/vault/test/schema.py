"""Run adapter SQL on host SQLite with opaque synthetic blobs, without Android."""
import pathlib
import re
import sqlite3

source = (pathlib.Path(__file__).resolve().parents[1] / "database/EncryptedRows.java").read_text()
sql = dict(re.findall(r'static final String (\w+) = "(.*)";', source))
db = sqlite3.connect(":memory:")
blob = bytes(68)
slot = lambda i: f"{i:032x}"

def check(value, label):
    if not value:
        raise AssertionError(label)
    print("PASS SQLite", label)

def blocked(name, target, body):
    try:
        with db:
            db.execute(sql["ADD"], (target, body))
    except sqlite3.IntegrityError:
        print("PASS SQLite", name)
        return
    raise AssertionError(name)

with db:
    db.execute(sql["CREATE"])
    db.execute(sql["ADD"], (slot(0), blob))
with db:
    db.execute(sql["CAP"])
check(db.execute(sql["GET"], (slot(0),)).fetchone() == (blob,), "v1 to v2 retains row")
check(db.execute(sql["GET"], ("' OR 1=1 --",)).fetchone() is None, "bound lookup")
blocked("short blob", slot(1), blob[:-1])
blocked("large blob", slot(1), bytes(262213))
blocked("duplicate row", slot(0), blob)
try:
    with db:
        db.execute(sql["ADD"], (slot(1), blob))
        db.execute(sql["ADD"], (slot(0), blob))
except sqlite3.IntegrityError:
    pass
check(db.execute(sql["GET"], (slot(1),)).fetchone() is None, "transaction rollback")
with db:
    db.executemany(sql["ADD"], ((slot(i), blob) for i in range(1, 256)))
blocked("row quota", slot(256), blob)
db.close()
