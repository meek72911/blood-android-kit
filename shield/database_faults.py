"""Host SQLite tests for failed upgrades, quota and corruption. No Android claims."""
import pathlib, re, sqlite3, tempfile, hashlib, shutil
P=pathlib.Path
sql=dict(re.findall(r'static final String (\w+) = "(.*)";',(P(__file__).parent/'vault/database/EncryptedRows.java').read_text()))
with tempfile.TemporaryDirectory() as tmp:
    d=P(tmp)
    db=sqlite3.connect(d/'source')
    row=('0'*32,bytes(68))
    with db:
        db.execute(sql['CREATE'])
        db.execute(sql['ADD'],row)
        db.execute('PRAGMA user_version=1')
    try:
        with db:
            db.execute('BEGIN IMMEDIATE')
            db.execute(sql['CAP'])
            db.execute('PRAGMA user_version=2')
            db.execute(sql['ADD'],row)
    except sqlite3.IntegrityError: pass
    else: raise AssertionError()
    if db.execute('PRAGMA user_version').fetchone()!=(1,) or db.execute("SELECT name FROM sqlite_master WHERE type='trigger'").fetchall(): raise AssertionError()
    print('PASS interrupted migration retains version and rolls back trigger')
    pages=db.execute('PRAGMA page_count').fetchone()[0]
    db.execute(f'PRAGMA max_page_count={pages}')
    try:
        with db: db.execute(sql['ADD'],('1'*32,bytes(262212)))
    except sqlite3.OperationalError as exc:
        if exc.sqlite_errorcode!=sqlite3.SQLITE_FULL: raise
    else: raise AssertionError()
    if db.execute(sql['GET'],(row[0],)).fetchone()!=(row[1],): raise AssertionError()
    print('PASS SQLite full rollback')
    backup=sqlite3.connect(d/'backup')
    db.backup(backup)
    backup.close()
    db.close()
    original=(d/'source').read_bytes()
    for label,contents in [('truncated',original[:200]),('header',b'X'+original[1:])]:
        broken=d/label
        broken.write_bytes(contents)
        con=sqlite3.connect(broken.as_uri()+'?mode=ro',uri=True)
        try: con.execute(sql['GET'],(row[0],)).fetchall()
        except sqlite3.DatabaseError: pass
        else: raise AssertionError()
        finally: con.close()
        if broken.read_bytes()!=contents: raise AssertionError()
        print('PASS read-only refusal',label)
    shutil.copyfile(d/'backup',d/'restored')
    con=sqlite3.connect(d/'restored')
    if con.execute('PRAGMA integrity_check').fetchone()!=('ok',) or con.execute(sql['GET'],(row[0],)).fetchone()!=(row[1],) or original!=(d/'source').read_bytes(): raise AssertionError()
    con.close()
    print('PASS offline copy restore, integrity and original retention')
