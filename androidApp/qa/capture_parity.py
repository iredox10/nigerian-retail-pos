#!/usr/bin/env python3
"""Drive only an isolated QA app on an explicitly selected emulator. No real user phone/data."""
import json
import pathlib
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

serial, destination = sys.argv[1:]
assert serial.startswith('emulator-'), 'This visual fixture must never target a physical merchant phone'
out = pathlib.Path(destination)
out.mkdir(parents=True, exist_ok=True)
adb = ['adb', '-s', serial]
package = 'ng.retailpos.android.acceptance'
def call(*args):
    return subprocess.run(adb+list(args),capture_output=True,check=True,timeout=35).stdout.decode().strip()
def own_foreground():
    state=call('shell','dumpsys','activity','activities')
    resumed=[line for line in state.splitlines() if 'ResumedActivity' in line]
    activities=('pos.android.MainActivity','pos.android.qa.PhotoPreviewActivity')
    assert any(package+'/'+activity in line for line in resumed for activity in activities), 'QA app is not foreground; no screenshot or input allowed'
def nodes():
    own_foreground()
    call('shell','uiautomator','dump','/sdcard/retailpos-parity-ui.xml')
    return list(ET.fromstring(call('shell','cat','/sdcard/retailpos-parity-ui.xml')).iter('node'))
def tap(node):
    values=list(map(int,re.findall(r'\d+',node.attrib['bounds'])))
    x1,y1,x2,y2=values
    assert x2>x1 and y2>y1
    own_foreground();call('shell','input','tap',str((x1+x2)//2),str((y1+y2)//2))
def hide_keyboard():
    own_foreground()
    for attempt in range(3):
        try:
            state=call('shell','dumpsys','input_method')
            break
        except subprocess.CalledProcessError:
            if attempt==2: raise
            time.sleep(1)
    current=re.search(r'\bmInputShown\s*=\s*(true|false)\b',state)
    if current and current.group(1)=='true':
        own_foreground()
        call('shell','input','keyevent','KEYCODE_BACK')

def find_text(text, scroll=False):
    for direction in ((1, -1) if scroll else (0,)):
        previous = None
        for attempt in range(32 if scroll else 4):
            visible = nodes()
            for node in visible:
                if node.attrib.get('text') == text or node.attrib.get('content-desc') == text:
                    values = list(map(int, re.findall(r'\d+', node.attrib['bounds'])))
                    if node.attrib.get('enabled') == 'true' and len(values) == 4 and values[3] > values[1] and values[1] < 1250:
                        return node
            if scroll:
                signature = tuple((n.attrib.get('text'), n.attrib.get('content-desc'), n.attrib.get('bounds')) for n in visible)
                if signature == previous: break
                previous = signature
                own_foreground()
                # Overlapping viewports avoid flinging past short cards; reverse at an edge.
                start, end = ('900', '650') if direction == 1 else ('650', '900')
                call('shell', 'input', 'swipe', '360', start, '360', end, '600')
            time.sleep(.5)
    raise AssertionError('Could not find visible QA action: ' + text)

def tap_text(text, scroll=False):
    tap(find_text(text, scroll)); time.sleep(.5)

def assert_tablet_navigation(visible, height):
    names={'Sell','Sales','Stock','Customers','Money','More'}
    centres={}
    for node in visible:
        label=node.attrib.get('text')
        bounds=list(map(int,re.findall(r'\d+',node.attrib.get('bounds',''))))
        if label in names and len(bounds)==4 and bounds[2]>bounds[0] and bounds[3]>bounds[1] and bounds[1]>height*.55:
            centres[label]=(bounds[1]+bounds[3])/2
    assert set(centres)==names, 'All six labelled destinations must remain visible on the tablet'
    assert max(centres.values())-min(centres.values())<=4, 'Tablet destinations must use one labelled row'

def unlock_qa_shop_if_locked():
    visible=nodes()
    if not any(n.attrib.get('text')=='Open shop' for n in visible): return False
    assert any(n.attrib.get('text')=='CIParityShop' for n in visible), 'Expected only the disposable QA shop'
    fields=[n for n in visible if n.attrib.get('class')=='android.widget.EditText']
    assert len(fields)==1 and fields[0].attrib.get('password')=='true', 'Expected one owner password field'
    tap(fields[0]);call('shell','input','text','CI-only-owner-2026')
    hide_keyboard()
    tap_text('Open shop',scroll=True)
    time.sleep(1)
    return True

def scroll_to_top():
    for _ in range(8):
        own_foreground()
        call('shell','input','swipe','360','350','360','1000','300')

def screenshot(name, expected):
    assert any(n.attrib.get('text')==expected or n.attrib.get('content-desc')==expected for n in nodes()), 'Expected screen not shown: '+expected
    own_foreground()
    image=subprocess.run(adb+['exec-out','screencap','-p'],capture_output=True,check=True,timeout=20).stdout
    own_foreground()
    (out/(name+'.png')).write_bytes(image)

def assert_selected(label):
    tree=nodes()
    def matches(node):
        return node.attrib.get('text')==label or node.attrib.get('content-desc')==label
    assert any((node.attrib.get('selected')=='true' or node.attrib.get('checked')=='true') and any(matches(child) for child in node.iter('node')) for node in tree), 'Saved choice was not restored: '+label

def retain_failure(kind, error, traceback):
    # Only retain our disposable fixture; never capture another foreground app.
    try:
        own_foreground()
        call('shell', 'uiautomator', 'dump', '/sdcard/retailpos-parity-ui.xml')
        (out/'failure-ui.xml').write_text(call('shell', 'cat', '/sdcard/retailpos-parity-ui.xml'))
        own_foreground()
        result=subprocess.run(adb+['exec-out','screencap','-p'],capture_output=True,check=True,timeout=20)
        own_foreground()
        (out/'failure-screen.png').write_bytes(result.stdout)
    except Exception:
        pass
    try:
        (out/'failure-runtime.log').write_text(call('shell','logcat','-d','-s','AndroidRuntime:E'))
    except Exception:
        pass
    sys.__excepthook__(kind, error, traceback)
sys.excepthook=retain_failure

call('shell','am','start','--user','0','-W','-n',package+'/pos.android.MainActivity')
time.sleep(2)
fields=[n for n in nodes() if n.attrib.get('class')=='android.widget.EditText']
assert len(fields)==2, 'Expected a new isolated installation with two onboarding fields'
tap(fields[0]);call('shell','input','text','CIParityShop')
fields=[n for n in nodes() if n.attrib.get('class')=='android.widget.EditText']
tap(fields[1]);call('shell','input','text','CI-only-owner-2026')
hide_keyboard()
tap_text('Create shop',scroll=True)
time.sleep(2)
# The emulator belongs to this test job; disabling its connectivity proves local screens remain usable.
call('shell','svc','wifi','disable')
call('shell','svc','data','disable')
tap_text('More')
for action, title, filename in [
    ('CSV import','Import CSV items','csv-import'),
    ('Import product photos','Import product photos','bulk-product-photos'),
    ('Suppliers','Suppliers','suppliers'),
    ('Purchase orders','Purchase orders','purchase-orders'),
    ('Stock counts','Stock counts','stock-counts'),
    ('Supplier credit notes','Supplier credit notes','supplier-credits'),
    ('Reports','Reports','reports'),
    ('Reorder suggestions','Reorder suggestions','reorder'),
    ('Shop & receipt details','Shop & receipt details','shop-receipt-settings'),
]:
    # More retains its previous position; each tool search starts above that position.
    scroll_to_top()
    tap_text(action,scroll=True)
    screenshot(filename,title)
    if action=='Shop & receipt details':
        tap_text('Receipt design')
        tap_text('Double line',scroll=True)
        tap_text('Centre',scroll=True)
        screenshot('receipt-design-controls','Heading alignment')
        tap_text('Rendered receipt design preview, page 1',scroll=True)
        screenshot('receipt-design-pdf-preview','Rendered receipt design preview, page 1')
        tap_text('Review receipt details',scroll=True)
        tap_text('Save receipt details',scroll=True)
        time.sleep(1)
        scroll_to_top()
        screenshot('receipt-design-saved','Receipt details and design saved for new sales.')
        call('shell','am','force-stop',package)
        call('shell','am','start','--user','0','-W','-n',package+'/pos.android.MainActivity')
        time.sleep(2)
        assert unlock_qa_shop_if_locked(), 'Expected owner sign-in after restart'
        tap_text('More')
        scroll_to_top()
        tap_text('Shop & receipt details',scroll=True)
        tap_text('Receipt design')
        find_text('Centre', scroll=True)
        assert_selected('Centre')
        scroll_to_top()
        find_text('Double line', scroll=True)
        assert_selected('Double line')
        screenshot('receipt-design-reopened','Double line')

    tap_text('Back to shop tools')
# The separate-process photo fixture uses generated images and an in-memory shop only.
call('shell','am','start','--user','0','-W','-n',package+'/pos.android.qa.PhotoPreviewActivity')
time.sleep(1)
tap_text('Product photos')
find_text('Additional photos',scroll=True)
screenshot('product-photo-gallery','Additional photos')
tap_text('Edit main photo',scroll=True)
tap_text('Crop or rotate')
tap_text('Rotate right')
find_text('Left (%)',scroll=True)
screenshot('product-photo-adjust-controls','Left (%)')
tap_text('Use adjusted image')
find_text('Why is this image changing?',scroll=True)
screenshot('product-photo-adjusted-main','Why is this image changing?')

def photo_reason(reason):
    find_text('Why is this image changing?', scroll=True)
    for attempt in range(8):
        snapshot=nodes()
        fields=[n for n in snapshot if n.attrib.get('class')=='android.widget.EditText']
        assert len(fields)==1, 'Expected just the image-change reason field'
        bounds=list(map(int,re.findall(r'\d+',fields[0].attrib['bounds'])))
        # A ScrollView that fits its content reports scrollable=false.
        viewports=[list(map(int,re.findall(r'\d+',n.attrib['bounds']))) for n in snapshot if n.attrib.get('class')=='android.widget.ScrollView' or n.attrib.get('scrollable')=='true']
        viewport=next((v for v in viewports if v[0]<=bounds[0] and v[2]>=bounds[2] and v[1]<=bounds[1]<v[3]),None)
        if fields[0].attrib.get('enabled')=='true' and viewport and bounds[3]<=viewport[3] and bounds[3]-bounds[1]>=56:
            break
        own_foreground()
        has_rect=bounds[2]>bounds[0] and bounds[3]>bounds[1]
        start,end=('650','900') if has_rect and viewport is None and bounds[1]<300 else ('900','650')
        call('shell','input','swipe','360',start,'360',end,'600')
        time.sleep(.5)
    else: raise AssertionError('Image reason field was not usable within the dialog viewport')
    tap(fields[0])
    assert any(n.attrib.get('class')=='android.widget.EditText' and n.attrib.get('focused')=='true' for n in nodes()), 'Image reason field did not receive focus'
    call('shell','input','text',reason)
    assert any(n.attrib.get('class')=='android.widget.EditText' and n.attrib.get('text')==reason for n in nodes()), 'Image reason text was not entered'
    hide_keyboard()

photo_reason('QA-main-photo-rotation')
tap_text('Save image')
find_text('Image saved on this device. Earlier versions are kept.',scroll=True)
tap_text('Edit photo 1',scroll=True)
tap_text('Crop or rotate')
tap_text('Rotate left')
tap_text('Use adjusted image')
photo_reason('QA-additional-photo-rotation')
tap_text('Save image')
find_text('Image saved on this device. Earlier versions are kept.',scroll=True)
tap_text('Edit photo 2',scroll=True)
tap_text('Remove saved image',scroll=True)
photo_reason('QA-unused-photo-removal')
tap_text('Save image removal')
find_text('Image removed. Earlier images remain in history.',scroll=True)
screenshot('product-photo-removal','Image removed. Earlier images remain in history.')
find_text('1 of 6 views saved. These do not replace the main photo.',scroll=True)
tap_text('View image history',scroll=True)
find_text('Main photo · Revision 2',scroll=True)
screenshot('product-photo-history','Main photo · Revision 2')
tap_text('Close')
tap_text('Close photo sample')
time.sleep(1)
# The normal app locks after a minute in the background while this fixture runs.
unlock_qa_shop_if_locked()
tap_text('Stock')
screenshot('shop-after-photo-sample','No matching items')
assert any(n.attrib.get('text')=='CIParityShop' for n in nodes()), 'The normal sample shop was not retained'
assert not any('QA sample product' in n.attrib.get('text','') for n in nodes()), 'Photo fixture leaked into the shop'
tap_text('Sell')
call('shell','wm','size','1280x800')
call('shell','wm','density','160')
time.sleep(1)
unlock_qa_shop_if_locked()
assert_tablet_navigation(nodes(),800)
screenshot('tablet-labelled-navigation','More')
call('shell','wm','size','720x1280')
call('shell','wm','density','280')
(out/'review.json').write_text(json.dumps({'device':serial,'qaPackage':package,'sampleShopOnly':True,'offlineScreensCaptured':20,'tabletNavigationRendered':True,'receiptDesignPersistedAfterRestart':True,'receiptDesignPdfPreviewCaptured':True,'mainPhotoRotationSaved':True,'galleryPhotoEditedAndRemovedWithHistory':True,'photoFixtureKeptOutOfNormalShop':True,'fullMerchantUsabilityResearch':False,'csvPickerImportJourneyVerified':False,'photoPickerJourneyVerified':False},indent=2)+'\n')
print('Captured twenty actual QA screens with offline receipt and photo workflows; merchant research and full picker journeys remain separate.')
