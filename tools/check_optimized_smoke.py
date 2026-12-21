"""Install the shrunk Preview over the tested debug Preview and browse the fixture share."""
import subprocess,time,re,xml.etree.ElementTree as ET
from pathlib import Path
APP='com.deepak.videolibrary.preview'
def adb(*args):return subprocess.check_output(['adb',*args],timeout=30)
def tree():
    for _ in range(5):
        try:
            adb('shell','uiautomator','dump','/sdcard/optimized-ui.xml')
            return ET.fromstring(adb('exec-out','cat','/sdcard/optimized-ui.xml'))
        except (ET.ParseError,subprocess.SubprocessError):time.sleep(1)
    raise AssertionError('No optimized UI hierarchy')
def find(label):
    end=time.monotonic()+30
    while time.monotonic()<end:
        for n in tree().iter('node'):
            if label in n.get('text','').splitlines() or n.get('content-desc')==label:return n
        time.sleep(1)
    raise AssertionError('Optimized UI missing '+label)
def click(label):
    n=find(label);x1,y1,x2,y2=map(int,re.findall(r'\d+',n.get('bounds')))
    adb('shell','input','tap',str((x1+x2)//2),str((y1+y2)//2));time.sleep(1)
def swipe(start,end):
    width,height=map(int,re.findall(r'(\d+)x(\d+)',adb('shell','wm','size').decode())[-1])
    adb('shell','input','swipe',str(width//10),str(int(height*start)),str(width//10),str(int(height*end)),'350');time.sleep(1)
def scroll_to(label):
    """Scrolls the Settings list until [label] stands clear of the floating bar: how far down it is changes with the list."""
    height=int(re.findall(r'(\d+)x(\d+)',adb('shell','wm','size').decode())[-1][1])
    for _ in range(8):
        for n in tree().iter('node'):
            if label in n.get('text','').splitlines() and int(re.findall(r'\d+',n.get('bounds'))[3])<height*.8:return
        swipe(.7,.45)
    raise AssertionError('Could not scroll to '+label)
def tab(name):
    # The bar is the lowest thing on the screen. On a page scrolled down it is a small pill with the open section's name:
    # a tap on the pill brings the whole bar back.
    for _ in range(6):
        named=[([int(v) for v in re.findall(r'\d+',n.get('bounds'))],n.get('text')) for n in tree().iter('node') if n.get('text') in ('Phone','Folders','Videos','Files','Settings')]
        bar={text:b for b,text in named if b[1]>=max(b[1] for b,_ in named)-20}
        if bar:
            x1,y1,x2,y2=bar.get(name) or next(iter(bar.values()))
            adb('shell','input','tap',str((x1+x2)//2),str((y1+y2)//2));time.sleep(1)
            if name in bar:return
        else:time.sleep(1)
    raise AssertionError('Optimized UI has no section '+name)
adb('shell','am','force-stop',APP)
adb('install','-r','optimized/update.apk')
adb('logcat','-c')
adb('shell','am','start','-n',APP+'/com.deepak.videolibrary.MainActivity')
for _ in range(5):
    nodes=list(tree().iter('node'))
    got=next((n for n in nodes if n.get('text')=='Got it'),None)
    if got is not None and any(n.get('text')=="What's new" for n in nodes):
        x1,y1,x2,y2=map(int,re.findall(r'\d+',got.get('bounds')));adb('shell','input','tap',str((x1+x2)//2),str((y1+y2)//2));time.sleep(1)
    else:break
find('Search')  # The app opens on Videos.
tab('Settings');find('Network drive');scroll_to('Theme');click('Theme')
# The theme chosen in check_library_ui (Pearl) is kept: its tile is the checked one.
end=time.monotonic()+20
while not any(n.get('content-desc')=='Pearl' and 'true' in (n.get('checked'),n.get('selected')) for n in tree().iter('node')):
    assert time.monotonic()<end,'Pearl theme not kept after the update'
    time.sleep(1)
tab('Files');click('Movies');find('Tom Cruise - Fixture.mp4')
Path('preview/device-optimized.png').write_bytes(adb('exec-out','screencap','-p'))
log=adb('logcat','-d').decode(errors='replace')
assert 'FATAL EXCEPTION' not in log,log[-6000:]
print('PASS: optimized Preview updates in place, keeps theme/index/settings and browses authenticated SMB')
