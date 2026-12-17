"""Tablet smoke test against only the disposable CI share, using visible UI labels."""
import re
import shutil
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path

APP='com.deepak.videolibrary.preview'
NAME='Tom Cruise - Fixture.mp4'

def adb(*args):
    return subprocess.check_output(['adb',*map(str,args)],timeout=30)

def tree():
    # A cold activity can briefly have no accessibility root after resizing.
    # UiAutomator reports that on stdout without a failing exit code.
    text=''
    for _ in range(5):
        try:
            adb('shell','uiautomator','dump','/sdcard/library-ui.xml')
            text=adb('exec-out','cat','/sdcard/library-ui.xml').decode()
        except (subprocess.CalledProcessError,subprocess.TimeoutExpired) as error:
            # The separate UiAutomator process can crash during a transition.
            text=str(error)
            time.sleep(1)
            continue
        try:
            root=ET.fromstring(text)
            # Screen resizing can hang the stock emulator launcher. Recover only
            # Quickstep, never an ANR from the app under test.
            if any("Quickstep isn't responding" in n.get('text','') for n in root.iter('node')):
                close=next(n for n in root.iter('node') if n.get('text')=='Close app')
                x1,y1,x2,y2=map(int,re.findall(r'\d+',close.attrib['bounds']))
                adb('shell','input','tap',(x1+x2)//2,(y1+y2)//2)
                adb('shell','am','start','-n',APP+'/com.deepak.videolibrary.MainActivity')
                print('Recovered stock emulator launcher after screen resize')
                time.sleep(1)
                continue
            Path('preview/device-ui.xml').write_text(text)
            return root
        except ET.ParseError:
            time.sleep(1)
    raise AssertionError('UiAutomator did not produce a hierarchy: '+text[:300])

def find(label,timeout=20):
    end=time.monotonic()+timeout
    while time.monotonic()<end:
        root=tree()
        for node in root.iter('node'):
            if node.get('content-desc')==label:
                return node
        for node in root.iter('node'):
            # Compose merges a clickable card's filename and secondary caption
            # into one accessibility node separated by newlines.
            if label in node.get('text','').splitlines() or node.get('content-desc')==label:
                return node
        time.sleep(.5)
    raise AssertionError('UI label not found: '+label)

def screen():
    return tuple(map(int,re.findall(r'(\d+)x(\d+)',adb('shell','wm','size').decode())[-1]))

def scroll_to(label, attempts=14, up=False, side=.75):
    """Scrolls the page at the right; with side=.1 the list of Settings pages, which stays at the left on a wide screen."""
    for _ in range(attempts):
        try:
            return find(label, timeout=1)
        except AssertionError:
            width,height=screen()
            start,end=(.3,.75) if up else (.75,.3)
            adb('shell','input','swipe',int(width*side),int(height*start),int(width*side),int(height*end),350)
    raise AssertionError('Could not scroll to '+label)

def gone(label, wait=3):
    """True when no node shows [label] after a short wait (for things that must be hidden)."""
    time.sleep(wait)
    return not any(n.get('content-desc')==label or label in n.get('text','').splitlines() for n in tree().iter('node'))

def box(node):
    return tuple(map(int,re.findall(r'\d+',node.attrib['bounds'])))

def tap(node):
    x1,y1,x2,y2=box(node)
    adb('shell','input','tap',(x1+x2)//2,(y1+y2)//2)
    time.sleep(.6)

SECTIONS=['Phone','Folders','Videos','Files','Settings']

def tab(name):
    """Open one of the app's sections from the bar, the lowest thing on the screen. On a page scrolled down the bar is a
    small pill with the open section's name: a tap on the pill brings the whole bar back."""
    for _ in range(6):
        named=sorted((n for n in tree().iter('node') if n.get('text') in SECTIONS),key=lambda n:box(n)[1])
        bar=[n for n in named if box(n)[1]>=box(named[-1])[1]-20]
        if bar:
            tap(next((n for n in bar if n.get('text')==name),bar[-1]))
            if any(n.get('text')==name for n in bar) and opened(name):
                return
        time.sleep(.6)
    raise AssertionError('No section in the bar: '+name)

def opened(name):
    """Whether the bar marks [name] as the open section. A tap can get lost while the app is still starting on the slow
    emulator (run 366: Folders tapped, Videos stayed), so [tab] then taps again, and says so."""
    nodes=list(tree().iter('node'))
    marked=[box(n) for n in nodes if n.get('selected')=='true']
    names=[box(n) for n in nodes if n.get('text')==name]
    # The mark lies on the item around the name.
    if any(l<=x1 and t<=y1 and x2<=r and y2<=b for l,t,r,b in marked for x1,y1,x2,y2 in names):
        return True
    print('The tap on '+name+' did not open it: tapping again')
    return False

def page(title):
    """Open a Settings page from the list: beside it on a wide screen, in its place on a phone."""
    settings_index()
    try:
        scroll_to(title,attempts=3,up=True,side=.1)
    except AssertionError:
        scroll_to(title,side=.1)
    click(title)

THEMES=['Ocean','Pearl','Gallery','Prism','Liquid Glass','Clear Glass','Cinema Glass','Cinema Droplet','Lagoon Glass','Redline','Sugar Pop','Nightwave','Fiesta']

def pick_theme(theme):
    """The themes stand in one row that scrolls sideways: bring the tile wholly into the row, tap it, and look again
    whether it was taken. UiAutomator also lists a tile that has been scrolled out of the row."""
    for _ in range(16):
        nodes=list(tree().iter('node'))
        tiles={n.get('content-desc'):n for n in nodes if n.get('content-desc') in THEMES}
        if not tiles:
            time.sleep(.5)
            continue
        if theme in tiles and 'true' in (tiles[theme].get('checked'),tiles[theme].get('selected')):
            return
        _,top,_,bottom=box(next(iter(tiles.values())))
        left,_,right,_=next(box(n) for n in nodes if n.get('class')=='android.widget.HorizontalScrollView' and box(n)[1]<=top and bottom<=box(n)[3])
        inside=[t for t in THEMES if t in tiles and left<=box(tiles[t])[0] and box(tiles[t])[2]<=right]
        if theme in inside:
            tap(tiles[theme])
            continue
        start,end=(.75,.35) if THEMES.index(theme)>THEMES.index(inside[0]) else (.35,.75)
        y=(top+bottom)//2
        adb('shell','input','swipe',int(left+(right-left)*start),y,int(left+(right-left)*end),y,400)
        time.sleep(.6)
    raise AssertionError('Theme tile not taken: '+theme)

def settings_index():
    # Sub-pages are two levels deep: Back until the index shows.
    for _ in range(3):
        try:
            find('Back to Settings', timeout=1)
            click('Back to Settings')
        except AssertionError:
            break

def click(label,long=False,last=False):
    node=find(label)
    if last:
        # The same video can sit in Continue watching (top) and in the main list (below): use the lowest one.
        matches=[n for n in tree().iter('node') if label in n.get('text','').splitlines() or n.get('content-desc')==label]
        node=max(matches,key=lambda n:int(re.findall(r'\d+',n.attrib['bounds'])[1]))
    x1,y1,x2,y2=map(int,re.findall(r'\d+',node.attrib['bounds']))
    x,y=(x1+x2)//2,(y1+y2)//2
    if long:
        adb('shell','input','swipe',x,y,x,y,900)
    else:
        adb('shell','input','tap',x,y)
    time.sleep(.6)

def menu_click(label):
    """Choose a line in a long-press menu: menus show five lines, the rest behind More… (design phase 2026-12)."""
    try:
        find(label, timeout=2)
    except AssertionError:
        click('More…')
    click(label)

def theme_chosen(theme):
    """The theme tile is the chosen one: its node is checked or selected (a radio-button tile)."""
    end=time.monotonic()+10
    while time.monotonic()<end:
        node=next((n for n in tree().iter('node') if n.get('content-desc')==theme),None)
        if node is not None and 'true' in (node.get('checked'),node.get('selected')):
            return
        time.sleep(.5)
    raise AssertionError('Theme tile not chosen: '+theme)

def screenshot(name):
    Path('preview/device-'+name+'.png').write_bytes(adb('exec-out','screencap','-p'))

def enter_text(value):
    field=next(n for n in tree().iter('node') if n.get('class')=='android.widget.EditText')
    x1,y1,x2,y2=map(int,re.findall(r'\d+',field.attrib['bounds']))
    adb('shell','input','tap',(x1+x2)//2,(y1+y2)//2)
    adb('shell','input','text',value)

try:
    adb('shell','settings','put','secure','immersive_mode_confirmations','confirmed')
    adb('shell','wm','size','2560x1600')
    adb('shell','wm','density','240')
    adb('shell','am','force-stop',APP)
    adb('shell','am','start','-n',APP+'/com.deepak.videolibrary.MainActivity')
    # Android 13+ can show the app's normal notification-permission prompt.
    # Handle the system dialog before looking for app tabs.
    for _ in range(10):
        nodes=list(tree().iter('node'))
        allow=next((n for n in nodes if n.get('resource-id','').endswith(':id/permission_allow_button')),None)
        if allow is not None:
            x1,y1,x2,y2=map(int,re.findall(r'\d+',allow.attrib['bounds']))
            adb('shell','input','tap',(x1+x2)//2,(y1+y2)//2)
            time.sleep(1)
        elif any(n.get('text')=="What's new" for n in nodes) and any(n.get('text')=='Got it' for n in nodes):
            # The release notes show once after an update; close them like a user would.
            got=next(n for n in nodes if n.get('text')=='Got it')
            x1,y1,x2,y2=map(int,re.findall(r'\d+',got.attrib['bounds']))
            adb('shell','input','tap',(x1+x2)//2,(y1+y2)//2)
            time.sleep(1)
        elif any(n.get('text')=='Folders' for n in nodes):
            break
        else:
            time.sleep(1)
    # The release notes can open a moment after the tabs appear (on slower emulators), covering them.
    for _ in range(5):
        nodes=list(tree().iter('node'))
        if not any(n.get('text')=="What's new" for n in nodes):
            break
        got=next((n for n in nodes if n.get('text')=='Got it'),None)
        if got is not None:
            x1,y1,x2,y2=map(int,re.findall(r'\d+',got.attrib['bounds']))
            adb('shell','input','tap',(x1+x2)//2,(y1+y2)//2)
        else:
            adb('shell','input','keyevent','4')  # Back closes the notes like Got it.
        time.sleep(1)
    # The app opens on Videos (2026-12-16).
    find('Search');tab('Folders');find('Virtual folders');find('Original folders')
    click('Virtual folders');find('New virtual folder')
    labels=[n.get('text','') for n in tree().iter('node')]
    assert not any('Choose source folders' in label for label in labels)
    # Make a virtual folder by hand, give it a drive folder, and its subfolders are made from the file names.
    click('New virtual folder');enter_text('Hollywood');click('Rename')
    click('Choose folder Movies');click('Done')
    find('Hollywood');click('Hollywood')
    # The fixture video was filed by hand into Favourites in the upgraded library, and a hand-made choice is kept,
    # so that is the subfolder generated here. (The file-name rule itself is covered by unit tests.)
    end=time.monotonic()+150
    while time.monotonic()<end:
        labels=[line for n in tree().iter('node') for line in n.get('text','').splitlines()]
        if 'Favourites' in labels or 'Tom Cruise' in labels:
            break
        time.sleep(2)
    else:
        raise AssertionError('The virtual folder showed no subfolder: '+repr(labels[:40]))
    adb('shell','input','keyevent','4')  # Back from the virtual folder to the list.
    find('Hollywood')
    print('PASS: a virtual folder reads its chosen drive folder and shows the subfolder of the video filed there')
    tab('Settings')
    # One list of pages in four groups (2026-12-15). On this wide screen it stays at the left, the page opens beside it.
    find('Connection');find('Network drive');scroll_to('Diagnostics',side=.1);scroll_to('Network drive',up=True,side=.1)
    screenshot('settings-categories')
    page('Network drive');find('Server address');find('Share name');scroll_to('Domain (optional)');scroll_to('Require SMB encryption')
    # Playback settings were intentionally removed. Gestures stay enabled in the player.
    page('Online matching');find('Match online')
    page('Theme')
    # The first six, then one of the Cinema looks and one of the Studio ones; content description = theme name, and the
    # chosen tile is checked.
    for theme in ['Ocean','Gallery','Prism','Clear Glass','Liquid Glass','Cinema Glass','Sugar Pop','Pearl']:
        pick_theme(theme);theme_chosen(theme)
    screenshot('pearl-theme')
    adb('shell','am','force-stop',APP)
    adb('shell','am','start','-n',APP+'/com.deepak.videolibrary.MainActivity')
    find('Search')  # Wait for the fresh first page after the restart.
    tab('Settings');page('Theme');theme_chosen('Pearl')
    print('PASS: theme choices apply live and persist across restart')
    tab('Folders')
    click('Original folders')
    # Original folders lists only the folders you add: add the fixture's Movies folder first.
    click('Add folders');click('Choose folder Movies');click('Done')
    find('Movies');screenshot('originals')
    # Holding a video opens its menu (the same as folders); Select starts selecting.
    tab('Videos');click(NAME,long=True,last=True);menu_click('Select')
    # Holding a video selects it; the header shows one Select all / Unselect all button and Delete.
    find('Delete selected')
    # With every video already ticked the same button reads Unselect all.
    try:
        click('Select all')
    except AssertionError:
        find('Unselect all')
    # The Videos view can include the same SMB fixture in multiple library
    # sections. Select all operates on the visible library selection, so do not
    # assume that exactly one item is indexed at this point.
    end = time.monotonic() + 20
    while time.monotonic() < end:
        if any(re.fullmatch(r'[1-9][0-9]* selected', n.get('text', ''))
               for n in tree().iter('node')):
            break
        time.sleep(.5)
    else:
        raise AssertionError('Select all did not produce a nonzero selection count')
    screenshot('selection')
    click('More selection actions');click('Copy')
    tab('Folders');click('Original folders');click('Paste…')
    click('Destination');click('Paste here')
    target=Path('/tmp/videolibrary-fixtures/Destination')/NAME
    for _ in range(60):
        if target.exists():break
        time.sleep(1)
    assert target.read_bytes()==(Path('/tmp/videolibrary-fixtures/Movies')/NAME).read_bytes()
    print('PASS: Select all in Videos -> shared Copy -> Paste from Original folders')
    tab('Videos');click(NAME,long=True);menu_click('Hide')
    # Videos now lists two copies of NAME (Movies and the one pasted into Destination), and the long press can land on
    # either, so the hidden one must be missing from one of the two folders. Hiding is saved in the background, so
    # each folder gets up to 10 s.
    def hidden_here():
        end = time.monotonic() + 10
        while time.monotonic() < end:
            if gone(NAME, wait=1):
                return True
        return False
    tab('Files');click('Movies')
    hidden = hidden_here()
    if not hidden:
        adb('shell','input','keyevent','4')  # Back to the share's top folder.
        click('Destination')
        hidden = hidden_here()
    screenshot('hidden-in-explorer')
    assert hidden, 'A hidden video must not be listed in Files'
    tab('Settings');page('Hidden items');find('Hidden files and folders');click('Unhide all (1)')
    find('No hidden items.');screenshot('unhide')
    adb('shell','input','keyevent','4')  # Back from Hidden items to Settings.
    print('PASS: hidden video is left out of Files and can be restored in Settings')
    tab('Folders');click('Custom folders');click('Add custom folder');click('Create filename collection')
    enter_text('Cruise');click('Create');find('Cruise')
    click('Cruise');click(NAME,long=True);click('Select');click('Select all');find('2 selected');click('Done')
    print('PASS: automatic custom folder matches filenames and supports Select all')
    tab('Folders');click('Custom folders');click('Add custom folder');click('Add drive folders')
    click('Choose folder Movies');click('Done');find('Movies')
    print('PASS: live folders can be added to Custom folders')
    # Put many live, unindexed files before the failed video in the real listing.
    for i in range(80):
        (target.parent/f'A{i:03}.txt').write_text('fixture')
    tab('Settings');page('Artwork');scroll_to('Failed thumbnails');click('Failed thumbnails');find(NAME);click(NAME);click('Open folder in File Explorer')
    find('Target file: '+NAME);screenshot('exact-file-jump')
    labels=[n.get('text','') for n in tree().iter('node')]
    assert 'A000.txt' not in labels, 'Shortcut must scroll beyond the first page'
    print('PASS: failed-thumbnail shortcut scrolls to the exact file and highlights it')
    # The floating toolbar is the only navigation now.
    tab('Folders');find('Custom folders');screenshot('floating-navigation')
    # Publish codec fixtures only now so background refresh cannot change the
    # earlier one-video selection scenario. Exercise generated WMV8 and real WMV9.
    for source,name in [('/tmp/videolibrary-sample.wmv','Sample.wmv'),('/tmp/videolibrary-wmv9.wmv','WMV9.wmv')]:
        shutil.copyfile(source,'/tmp/videolibrary-fixtures/Movies/'+name)
        if name=='Sample.wmv':
            tab('Files');click('Go to Share root');click('Movies')
        else:
            click('Refresh')
        adb('logcat','-c');click(name)
        for _ in range(40):
            output=adb('logcat','-d','-s','SmbWmv:I','*:S').decode(errors='replace')
            if 'video_output_active' in output:break
            time.sleep(1)
        else:
            raise AssertionError(name+' did not produce advancing video output: '+output)
        Path('preview/device-wmv-log.txt').write_text(output)
        screenshot('wmv-playing' if name=='Sample.wmv' else 'wmv9-playing')
        # Android 15 may place its one-time immersive tutorial over the player.
        # Back first dismisses that tutorial, so wait for the actual browser.
        for _ in range(10):
            nodes=list(tree().iter('node'))
            if any(n.get('text')=='Refresh' or n.get('content-desc')=='Refresh' for n in nodes):
                break
            # Use the current hierarchy directly: the system tutorial cannot
            # reliably be dismissed with Back, and may vanish before a lookup.
            got_it=next((n for n in nodes if n.get('text')=='Got it'),None)
            if got_it is not None and any(n.get('text')=='Viewing full screen' for n in nodes):
                x1,y1,x2,y2=map(int,re.findall(r'\d+',got_it.attrib['bounds']))
                adb('shell','input','tap',(x1+x2)//2,(y1+y2)//2)
            else:
                adb('shell','input','keyevent','4')
            time.sleep(1)
        find('Refresh')
        print('PASS: '+name+' streams from SMB with advancing video output')

    # Native visual review at exact logical widths, after the existing functional checks.
    for width,height,density,label in [(780,1688,320,'phone-390'),(1536,2048,320,'tablet-768'),(2560,1600,320,'landscape-1280')]:
        adb('shell','wm','size',str(width)+'x'+str(height))
        adb('shell','wm','density',str(density))
        adb('shell','am','force-stop',APP)
        adb('shell','am','start','-n',APP+'/com.deepak.videolibrary.MainActivity')
        find('Search');tab('Folders');find('Custom folders')
        screenshot('redesign-'+label+'-folders')
        tab('Videos');find('Search')
        screenshot('redesign-'+label+'-videos')
        tab('Settings');settings_index();find('Connection')
        screenshot('redesign-'+label+'-settings')
        print('PASS: native redesign renders at '+label)
    adb('shell','wm','size','2560x1600')
    adb('shell','wm','density','240')

except Exception:
    screenshot('failure')
    print('Visible labels:',[(n.get('text'),n.get('content-desc')) for n in tree().iter('node') if n.get('text') or n.get('content-desc')])
    log=adb('logcat','-d','-t','500')
    Path('preview/device-logcat.txt').write_bytes(log)
    print('\n'.join(line for line in log.decode(errors='replace').splitlines() if 'AndroidRuntime' in line or 'WorkManager' in line))
    raise
