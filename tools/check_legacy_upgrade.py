"""Exercise the real v3 -> v9 upgrade with the previous signed preview."""
import json
import sqlite3
import subprocess
import tempfile
import time
import struct
import zlib
from pathlib import Path
from xml.sax.saxutils import escape

APP = 'com.deepak.videolibrary.preview'
VIDEO = 'Movies/Tom Cruise - Fixture.mp4'

def adb(*args, data=None, check=True):
    return subprocess.run(['adb', *args], input=data, stdout=subprocess.PIPE,
                          stderr=subprocess.PIPE, check=check).stdout

def shell(command, **kwargs):
    return adb('shell', '-T', command, **kwargs)

def read(path):
    return adb('exec-out', 'run-as', APP, 'cat', path)

def write(path, data):
    shell(f"run-as {APP} sh -c 'cat > {path}'", data=data)

def launch():
    shell(f'am start -n {APP}/com.deepak.videolibrary.MainActivity')

def stop():
    shell(f'am force-stop {APP}')

def database(folder):
    target = Path(folder)/'library.db'
    target.write_bytes(read('databases/library.db'))
    for suffix in ('-wal', '-shm'):
        data=adb('exec-out','run-as',APP,'cat','databases/library.db'+suffix,check=False)
        if data:
            Path(str(target)+suffix).write_bytes(data)
    return sqlite3.connect(target)

adb('install','preview/legacy/update.apk')
launch()
for _ in range(30):
    if b'yes' in shell(f"run-as {APP} sh -c 'test -f databases/library.db && echo yes'",check=False):
        break
    time.sleep(1)
else:
    raise AssertionError('Legacy app did not create its library')
# File creation precedes Room's first schema transaction on a cold emulator.
# Wait for that transaction, rather than stopping as soon as an empty file exists.
time.sleep(5)
stop()
with tempfile.TemporaryDirectory() as folder:
    db=database(folder)
    version=db.execute('PRAGMA user_version').fetchone()[0]
    assert version==3, f'Expected legacy schema 3, got {version}'
    db.execute('PRAGMA wal_checkpoint(TRUNCATE)')
    db.execute('PRAGMA journal_mode=DELETE')
    db.execute('INSERT INTO custom_folders(name) VALUES (?)',('Favourites',))
    db.execute('INSERT INTO videos(id,relativePath,name,parentDir,size,modified,groupKey,customGroup,thumbStatus,lastSeenSession,addedAt) VALUES (?,?,?,?,?,?,?,?,?,?,?)',
               (9001,VIDEO,VIDEO.split('/')[-1],'Movies',2097152,1,'Tom Cruise','Favourites','DONE',0,1))
    db.execute('INSERT INTO playback_state(connectionKey,path,positionMs,durationMs,hidden,updatedAt) VALUES (?,?,?,?,?,?)',('10.0.2.2/fixtures',VIDEO,60000,120000,0,1))
    db.commit()
    db.close()
    shell(f"run-as {APP} sh -c 'rm -f databases/library.db-wal databases/library.db-shm; mkdir -p files/thumbs'")
    write('databases/library.db',(Path(folder)/'library.db').read_bytes())

def chunk(kind, data):
    return struct.pack('!I',len(data))+kind+data+struct.pack('!I',zlib.crc32(kind+data)&0xffffffff)
png=b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',struct.pack('!2I5B',1,1,8,2,0,0,0))+chunk(b'IDAT',zlib.compress(b'\x00\xff\x00\x00'))+chunk(b'IEND',b'')
write('files/thumbs/9001.jpg',png)
write('shared_prefs/smb_settings.xml',b'<?xml version="1.0" encoding="utf-8"?><map><string name="host">10.0.2.2</string><string name="share">fixtures</string><string name="root"></string><string name="user">vlfixture</string><boolean name="save_password" value="false" /></map>')
write('shared_prefs/player_prefs.xml',b'<?xml version="1.0" encoding="utf-8"?><map><boolean name="database_history_imported_v3" value="true" /><float name="hold_speed" value="1.75" /></map>')
def preferences(entries):
    text=''.join(f'<string name="10.0.2.2/fixtures">{escape(value)}</string>' for value in entries)
    return f'<?xml version="1.0" encoding="utf-8"?><map>{text}</map>'.encode()
# The folders you make lay in the preferences until schema 9 (Phase 6C): one of each kind, which the update moves.
write('shared_prefs/virtual_sets.xml',preferences([json.dumps([{'id':'v1','name':'Sample','folders':['Movies'],'renames':{'tom cruise':'Tommy'},'hidden':['someone'],'files':['Clips/One.mp4'],'parent':None}])]))
write('shared_prefs/own_folders.xml',preferences([json.dumps([{'id':'c1','name':'By hand','folders':['Shows'],'files':['Clips/Two.mp4'],'parent':None}])]))
adb('install','-r','preview/base.apk')
launch()
for _ in range(40):
    if b'database_history_imported_v3' in adb('exec-out','run-as',APP,'cat','shared_prefs/player_prefs.xml',check=False):
        break
    time.sleep(1)
else:
    raise AssertionError('Database history migration did not finish')
time.sleep(5)  # The existing history flag does not prove Room has opened schema 9.
stop()
with tempfile.TemporaryDirectory() as folder:
    db=database(folder)
    assert db.execute('PRAGMA user_version').fetchone()[0]==9
    # Schema 9 (shared folders, Phase 6C): both folders came over from the preferences with everything in them, once;
    # nothing has been fetched from a server, and nothing waits for one.
    assert db.execute('SELECT person,kind,id,parentSharedId,name,grouped FROM user_folders ORDER BY place').fetchall()==[('me','virtual','v1',None,'Sample',1),('me','custom','c1',None,'By hand',1)]
    assert db.execute('SELECT f.id,e.what,e.value,e.title FROM user_folder_entries e JOIN user_folders f ON f.place=e.folder ORDER BY e.place').fetchall()==[
        ('v1','folder','Movies',None),('v1','file','Clips/One.mp4',None),('v1','title','tom cruise','Tommy'),('v1','out','someone',None),
        ('c1','folder','Shows',None),('c1','file','Clips/Two.mp4',None)]
    assert db.execute('SELECT person,cursor FROM shared_state').fetchall()==[('me',None)]
    assert db.execute('SELECT COUNT(*) FROM shared_queue').fetchone()[0]==0
    # Schema 8 (watch progress, Phase 4B): an upgraded place is neither removed nor waiting for the server.
    assert db.execute('SELECT removedAt,saveUnsent,removalUnsent FROM playback_state WHERE connectionKey=? AND path=?',('10.0.2.2/fixtures',VIDEO)).fetchone()==(0,0,0)
    # Schema 7 (SkyWing Server artwork, Phase 3B): the four artwork tables exist, and an upgraded library is not
    # attached, so they are empty.
    for table in ('server_art_owners','server_art_files','server_names','pending_choices'):
        assert db.execute(f'SELECT COUNT(*) FROM {table}').fetchone()[0]==0, table
    # Schema 6 (SkyWing Server, Phase 2B): an upgraded library is not attached, so no row has a server link.
    assert db.execute('SELECT serverId,serverDurationMs,serverMark FROM videos WHERE relativePath=?',(VIDEO,)).fetchone()==(None,None,0)
    assert db.execute('SELECT id,thumbStatus,customGroup FROM videos WHERE relativePath=?',(VIDEO,)).fetchone()==(9001,'DONE','Favourites')
    assert db.execute('SELECT positionMs,durationMs FROM playback_state WHERE connectionKey=? AND path=?',('10.0.2.2/fixtures',VIDEO)).fetchone()==(60000,120000)
    db.close()
assert read('files/thumbs/9001.jpg')==png
assert b'hold_speed' in read('shared_prefs/player_prefs.xml')
assert b'resume_path_' not in read('shared_prefs/player_prefs.xml')
print('PASS: real preview upgrade preserves indexed IDs, artwork, assignments, folders, settings and migrates resume history')
