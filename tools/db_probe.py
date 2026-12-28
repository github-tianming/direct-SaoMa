import subprocess, sqlite3, tempfile, os
ADB = r"F:\ai-touching-toolchains\android-sdk\platform-tools\adb.exe"
d = tempfile.mkdtemp()
for name in ["saoma.db", "saoma.db-wal", "saoma.db-shm"]:
    out = os.path.join(d, name)
    try:
        data = subprocess.check_output([ADB, "exec-out", "run-as", "com.saoma.quickwheel", "cat", "databases/" + name], stderr=subprocess.DEVNULL)
        open(out, "wb").write(data)
    except Exception as e:
        pass
con = sqlite3.connect(os.path.join(d, "saoma.db"))
print("usage:", con.execute("select * from usage_records").fetchall())
print("entries:", [(r[0], r[1], r[2]) for r in con.execute("select id, wheel, label from entries")])
for r in con.execute("select * from macros"):
    print("macro row:", [str(c)[:60] for c in r])
print("overrides:", con.execute("select * from entry_overrides").fetchall())
