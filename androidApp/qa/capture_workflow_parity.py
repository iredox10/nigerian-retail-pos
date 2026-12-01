#!/usr/bin/env python3
"""Capture real offline workflows only in the explicitly selected acceptance emulator fixture."""
import argparse
import json
import pathlib
import re
import subprocess
import time
import xml.etree.ElementTree as ET

PACKAGE = 'ng.retailpos.android.acceptance'
ACTIVITY = 'pos.android.qa.WorkflowPreviewActivity'
PROCESS = PACKAGE + ':workflowqa'
PRACTICE_ACTIVITY = 'pos.android.AndroidPracticeActivity'
PRACTICE_PROCESS = PACKAGE + ':practice'
SECTIONS = ('bundles', 'minimums', 'price-lists', 'promotions', 'variants', 'repacking',
            'customers', 'money', 'suppliers', 'quotations', 'sales', 'help', 'costs', 'ageing', 'labels', 'csv-exports', 'purchases')


def rect(node):
    values = list(map(int, re.findall(r'\d+', node.attrib.get('bounds', ''))))
    return tuple(values) if len(values) == 4 else (0, 0, 0, 0)


def labels(node):
    return (node.attrib.get('text', ''), node.attrib.get('content-desc', ''), node.attrib.get('hint', ''))


def field_for_label(root, label):
    """Compose may put the floating label inside the editable node or beside its value."""
    fields = [n for n in root.iter('node') if n.attrib.get('class') == 'android.widget.EditText']
    direct = [n for n in fields if any(label in labels(child) for child in n.iter('node'))]
    if len(direct) == 1:
        return direct[0]
    label_nodes = [n for n in root.iter('node') if label in labels(n)]
    adjacent = []
    for field in fields:
        x1, y1, x2, y2 = rect(field)
        for node in label_nodes:
            a, b, c, d = rect(node)
            if x1 <= a <= c <= x2 and ((y1 <= b < y2 and d > y1) or (0 <= y1 - d <= 64)):
                adjacent.append(field)
                break
    return adjacent[0] if len(adjacent) == 1 else None


def scroll_gesture(root, direction):
    viewports = [rect(n) for n in root.iter('node')
                 if n.attrib.get('class') != 'android.widget.HorizontalScrollView'
                 and (n.attrib.get('scrollable') == 'true' or n.attrib.get('class') == 'android.widget.ScrollView')]
    viewports = [r for r in viewports if r[2] - r[0] >= 96 and r[3] - r[1] >= 96]
    if not viewports:
        return None
    x1, y1, x2, y2 = max(viewports, key=lambda r: (r[2] - r[0]) * (r[3] - r[1]))
    top, bottom = int(y1 + (y2 - y1) * .30), int(y1 + (y2 - y1) * .80)
    return (str((x1 + x2) // 2), str(bottom if direction == 1 else top),
            str((x1 + x2) // 2), str(top if direction == 1 else bottom))


def field_inside_scroll_viewports(root, field):
    x1, y1, x2, y2 = rect(field)
    for parent in root.iter('node'):
        if parent.attrib.get('scrollable') == 'true' or parent.attrib.get('class') == 'android.widget.ScrollView':
            if any(child is field for child in parent.iter('node')):
                a, b, c, d = rect(parent)
                if not (a <= x1 < x2 <= c and b <= y1 < y2 <= d):
                    return False
    return True


class WorkflowCapture:
    def __init__(self, serial, destination):
        assert re.fullmatch(r'emulator-\d+', serial), 'Only an explicitly selected emulator is allowed'
        self.serial = serial
        self.adb = ['adb', '-s', serial]
        self.out = pathlib.Path(destination)
        self.out.mkdir(parents=True, exist_ok=True)
        self.captures = []
        self.writes = []
        self.section = None
        self.practice_phase = False
        self.practice_verified = False
        self.practice_cache_removed = False
        self.width, self.height = 720, 1280

    def call(self, *args):
        return subprocess.run(self.adb + list(args), capture_output=True, check=True, timeout=35).stdout.decode().strip()

    def own_foreground(self):
        state = self.call('shell', 'dumpsys', 'activity', 'activities')
        resumed = [line for line in state.splitlines() if 'ResumedActivity' in line]
        activity, process = (PRACTICE_ACTIVITY, PRACTICE_PROCESS) if self.practice_phase else (ACTIVITY, PROCESS)
        component = PACKAGE + '/' + activity
        assert any(re.search(re.escape(component) + r'(?=[\s}])', line) for line in resumed), 'Expected isolated QA activity is not foreground; no input or capture allowed'
        assert self.call('shell', 'pidof', process), 'Expected isolated QA process is absent: ' + process
        return {'activity': activity, 'process': process}

    def tree(self):
        self.own_foreground()
        self.call('shell', 'uiautomator', 'dump', '/sdcard/retailpos-workflow-qa.xml')
        return ET.fromstring(self.call('shell', 'cat', '/sdcard/retailpos-workflow-qa.xml'))

    def visible(self, node):
        x1, y1, x2, y2 = rect(node)
        return node.attrib.get('enabled') == 'true' and x2 > x1 and y2 > y1 and y1 >= 0 and y2 <= self.height - 16

    def tap(self, node):
        assert self.visible(node), 'QA action is not visibly actionable'
        x1, y1, x2, y2 = rect(node)
        self.own_foreground()
        self.call('shell', 'input', 'tap', str((x1 + x2) // 2), str((y1 + y2) // 2))
        time.sleep(.35)

    def swipe(self, direction, root):
        self.own_foreground()
        gesture = scroll_gesture(root, direction)
        if gesture is None:
            return
        # The dialog footer is outside its scroll viewport; use the observed container.
        self.call('shell', 'input', 'swipe', *gesture, '450')
        time.sleep(.25)

    def find(self, text=None, predicate=None, scroll=False):
        for direction in ((1, -1) if scroll else (0,)):
            previous = None
            for _ in range(24 if scroll else 6):
                root = self.tree()
                for node in root.iter('node'):
                    matches = text in labels(node) if text is not None else predicate(node)
                    if matches and self.visible(node):
                        return node
                if scroll:
                    signature = tuple((labels(n), n.attrib.get('bounds')) for n in root.iter('node'))
                    if signature == previous:
                        break
                    previous = signature
                    self.swipe(direction, root)
                else:
                    time.sleep(.5)
        raise AssertionError('Could not find visible workflow QA action: ' + str(text or predicate))

    def tap_text(self, text, scroll=True):
        self.tap(self.find(text=text, scroll=scroll))

    def hide_keyboard(self):
        self.own_foreground()
        state = self.call('shell', 'dumpsys', 'input_method')
        if re.search(r'\bmInputShown\s*=\s*true\b', state):
            self.call('shell', 'input', 'keyevent', 'KEYCODE_BACK')
            time.sleep(.25)

    def edit(self, label, value):
        assert re.fullmatch(r'[A-Za-z0-9_.-]+', value), 'Fixture input must be literal ASCII without shell metacharacters'
        for direction in (1, -1):
            previous = None
            for _ in range(20):
                root = self.tree()
                field = field_for_label(root, label)
                if field is not None and self.visible(field) and field_inside_scroll_viewports(root, field) and rect(field)[3] - rect(field)[1] >= 56:
                    self.tap(field)
                    focused = field_for_label(self.tree(), label)
                    assert focused is not None and focused.attrib.get('focused') == 'true', 'Labelled QA field did not receive focus: ' + label
                    self.own_foreground()
                    self.call('shell', 'input', 'keyevent', 'KEYCODE_MOVE_END')
                    # Clearing via key events is supported on API 30 as well as newer emulators.
                    self.call('shell', 'input', 'keyevent', *(['KEYCODE_DEL'] * 160))
                    self.call('shell', 'input', 'text', value)
                    entered = self.tree()
                    entered_field = field_for_label(entered, label)
                    assert entered_field is not None and any(value == text.replace(',', '') for text in labels(entered_field)), 'Text was not entered into ' + label
                    self.hide_keyboard()
                    return
                signature = tuple((labels(n), n.attrib.get('bounds')) for n in root.iter('node'))
                if signature == previous:
                    break
                previous = signature
                self.swipe(direction, root)
        raise AssertionError('Could not find editable labelled QA field: ' + label)

    def capture(self, name, expected):
        self.find(text=expected, scroll=True)
        root = self.tree()
        assert any(expected in labels(n) for n in root.iter('node')), 'Expected workflow content missing'
        surface = self.own_foreground()
        image = subprocess.run(self.adb + ['exec-out', 'screencap', '-p'], capture_output=True, check=True, timeout=20).stdout
        assert self.own_foreground() == surface, 'QA surface changed during capture'
        assert image.startswith(b'\x89PNG\r\n\x1a\n'), 'Expected actual emulator PNG'
        (self.out / (name + '.png')).write_bytes(image)
        ET.ElementTree(root).write(self.out / (name + '.xml'), encoding='utf-8', xml_declaration=True)
        self.captures.append({'name': name, 'section': self.section, 'visibleEvidence': expected, **surface})

    def open(self, section, title):
        assert not self.practice_phase, 'Exit the explicitly authorized practice phase first'
        assert section in SECTIONS
        self.section = section
        # Only this acceptance package is stopped; ordinary app packages are never targeted.
        self.call('shell', 'am', 'force-stop', PACKAGE)
        self.call('shell', 'am', 'start', '--user', '0', '-W', '-n', PACKAGE + '/' + ACTIVITY, '--es', 'section', section)
        self.wait_for_own_surface()
        self.find(text='QA workflows · Not a real shop')
        self.capture(section, title)

    def wait_for_own_surface(self):
        for attempt in range(20):
            try:
                return self.own_foreground()
            except AssertionError:
                if attempt == 19:
                    raise
                time.sleep(.25)

    def practice_from_help(self):
        assert self.section == 'help' and not self.practice_phase
        self.find(text='Help', scroll=True)
        self.tap_text('Open practice shop')
        self.practice_phase = True
        self.wait_for_own_surface()
        self.find(text='Practice—not real shop records')
        self.find(text='Practice rice', scroll=True)
        self.find(text='Practice soap', scroll=True)
        sessions = self.call('shell', 'run-as', PACKAGE, 'ls', '-A', 'cache/practice')
        assert sessions and all(re.fullmatch(r'session-[A-Za-z0-9_-]+', name) for name in sessions.splitlines()), 'Expected QA-only temporary practice session directories'
        self.capture('help-practice-sample-goods', 'Practice—not real shop records')
        self.tap_text('Exit practice')
        self.practice_phase = False
        self.wait_for_own_surface()
        self.find(text='QA workflows · Not a real shop')
        self.find(text='Help', scroll=True)
        for attempt in range(20):
            remaining = self.call('shell', 'run-as', PACKAGE, 'ls', '-A', 'cache/practice')
            if not remaining:
                break
            if attempt == 19:
                raise AssertionError('QA practice session directories were not removed after exit')
            time.sleep(.25)
        self.capture('help-after-practice-exit', 'Open practice shop')
        self.practice_verified = True
        self.practice_cache_removed = True

    def run(self):
        assert self.call('shell', 'getprop', 'ro.kernel.qemu') == '1', 'ADB target must report an emulator'
        size = re.findall(r'(\d+)x(\d+)', self.call('shell', 'wm', 'size'))
        assert size, 'Expected emulator display size'
        self.width, self.height = map(int, size[-1])
        installed = self.call('shell', 'pm', 'path', PACKAGE)
        assert installed.startswith('package:'), 'Retail POS QA must be installed'
        self.call('shell', 'svc', 'wifi', 'disable')
        self.call('shell', 'svc', 'data', 'disable')
        assert self.call('shell', 'settings', 'get', 'global', 'wifi_on') == '0', 'Wi-Fi must be disabled'
        assert self.call('shell', 'settings', 'get', 'global', 'mobile_data') == '0', 'Mobile data must be disabled'
        self.open('bundles', 'Bundles')
        self.tap_text('Edit bundle')
        self.edit('Bundle name', 'QA-renamed-soap-pair')
        self.edit('Reason for this revision', 'QA-reviewed-bundle-rename')
        self.tap_text('Review bundle definition')
        self.capture('bundle-definition-review', 'Save bundle')
        self.tap_text('Save bundle')
        self.find(text='Bundle definition saved on this device with revision history')
        self.tap_text('Definition history')
        self.capture('bundle-definition-history', 'QA-renamed-soap-pair · Revision 2')
        self.writes.append('bundleRenameWithRevisionHistory')

        self.open('minimums', 'Minimum selling prices')
        self.tap_text('Set minimum')
        # The first product alphabetically is measured rice; the field label states its exact unit.
        field = self.find(predicate=lambda n: any(t.startswith('Minimum per ') and t.endswith('(₦)') for t in labels(n)), scroll=True)
        label = next(t for t in labels(field) if t.startswith('Minimum per ') and t.endswith('(₦)'))
        self.edit(label, '100')
        self.edit('Why is the minimum changing?', 'QA-counted-minimum')
        self.tap_text('Review minimum')
        self.capture('minimum-review', 'Save minimum')
        self.tap_text('Save minimum')
        self.find(text='Minimum-price policy saved. Completed sales remain unchanged.', scroll=True)
        self.tap_text('History')
        self.capture('minimum-history', 'Minimum-price history')
        self.writes.append('minimumPriceWithHistory')

        self.open('price-lists', 'Price lists')
        self.tap_text('Edit list')
        self.capture('price-list-editor', 'Reason for this revision')
        self.open('promotions', 'Promotions')
        self.tap_text('Edit promotion')
        self.capture('promotion-editor', 'Promotion name')
        self.open('variants', 'Variant matrix')
        self.tap_text('View saved variants')
        self.capture('variant-saved-rows', 'SKU QA-TS-S · ₦3,000.00 / piece')
        self.tap_text('New variant matrix')
        self.capture('variant-matrix-editor', 'First option values (separate with commas)')

        self.open('repacking', 'Repack goods')
        self.tap_text('Repack using recipe')
        self.edit('Why are these goods being repacked?', 'QA-checked-rice-bag')
        self.tap_text('Review stock movements')
        self.capture('repacking-reviewed-movements', 'Save both stock movements')
        self.tap_text('I checked the actual goods used and packed.')
        self.tap_text('Save both stock movements')
        self.capture('repacking-completed-history', 'Both stock movements saved on this device')
        self.writes.append('repackingTwoMovementsWithHistory')

        self.open('customers', 'Customers')
        self.tap_text('Payments and debt corrections')
        self.tap(self.find(predicate=lambda n: any(t.startswith('Payment ') and t.endswith(' available') for t in labels(n)), scroll=True))
        self.tap_text('Use this receipt')
        self.edit('Amount to assign (₦)', '1000')
        self.tap_text('Review payment assignment')
        self.capture('customer-assignment-review', 'Customer debt stays the same')
        self.tap_text('Save payment assignment')
        self.find(text='Customer account correction saved with history')
        self.tap_text('Payments and debt corrections')
        self.capture('customer-saved-assignment', 'Undo assignment')
        self.writes.append('customerPaymentAssignmentWithHistory')

        self.open('money', 'Money')
        self.tap_text('Owner money in or out')
        self.tap_text('Record owner cash movement')
        self.edit("Owner's name", 'QA-owner')
        self.edit('Actual cash amount (₦)', '500')
        self.edit('Reason', 'QA-counted-owner-contribution')
        self.tap_text('Review actual cash')
        self.capture('owner-cash-review', 'Cash expected after movement')
        self.tap_text('I actually added this cash to the drawer.')
        self.tap_text('Save owner cash movement')
        self.capture('owner-cash-saved-history', 'Owner money added')
        self.writes.append('ownerContributionWithCashHistory')
        self.tap_text('Preview owner money CSV')
        self.capture('owner-money-csv-preview', 'Choose document and save CSV')

        self.open('suppliers', 'Suppliers')
        self.tap_text('Payments, returns and receipt history')
        self.capture('supplier-receipt-history', 'Return goods to supplier')
        self.open('quotations', 'Quotations')
        self.tap_text('Saved revision history')
        self.capture('quotation-revision-history', 'Quotation issued; no sale or payment recorded')
        self.open('sales', 'Sales')
        self.tap_text('Receipt ' + 'qa-cash-sale'[-8:])
        self.capture('sale-return-controls', 'Return items')
        self.open('help', 'Help')
        self.tap_text('Read steps')
        self.capture('help-local-steps', 'Done')
        self.tap_text('Done')
        self.practice_from_help()
        self.open('costs', 'Stock value & costs')
        self.tap_text('View source ledger')
        self.capture('stock-cost-source-ledger', 'Stock cost source ledger')
        self.open('ageing', 'Customer debt ageing')
        self.tap_text('Review unpaid receipt balances')
        self.capture('customer-ageing-receipts', 'QA Ada')
        self.tap_text('Cancel')
        self.open('labels', 'Barcode & price labels')
        self.tap_text('Review barcode label')
        self.capture('barcode-price-label-preview', 'Label preview for QA soap, piece, barcode 000012345678')
        self.open('purchases', 'Purchase orders')
        self.tap_text('View order and delivery history')
        self.tap_text('Preview order and delivery CSV')
        self.capture('purchase-order-delivery-csv-preview', 'Choose document and save CSV')
        self.open('csv-exports', 'Export CSV records')
        self.tap_text('Generate exact preview')
        self.capture('csv-saved-records-preview', 'Choose document & save CSV')
        self.tap_text('Close workflow sample')
        self.call('shell', 'am', 'force-stop', PACKAGE)
        metadata = {
            'device': self.serial, 'qaPackage': PACKAGE, 'activity': ACTIVITY, 'isolatedProcess': PROCESS,
            'sampleShopOnly': True, 'inMemoryFixture': True, 'cacheOnlyDraftDirectory': True,
            'wifiDisabled': True, 'mobileDataDisabled': True, 'offlineScreensCaptured': len(self.captures),
            'screens': self.captures, 'reviewedWritesVerifiedByVisibleHistory': self.writes,
            'fullMerchantUsabilityResearch': False, 'physicalDeviceAcceptance': False,
            'documentPickerJourneysVerified': False,
            'productionPracticeEntryAndExitVerified': self.practice_verified,
            'practiceCacheSessionRemovedAfterExit': self.practice_cache_removed,
        }
        (self.out / 'review.json').write_text(json.dumps(metadata, indent=2) + '\n')
        print(f'Captured {len(self.captures)} actual offline workflow QA screens and {len(self.writes)} reviewed writes.')

    def retain_failure(self):
        # Only the exact surface/process authorized for this phase can be captured.
        failure_surface = None
        try:
            root = self.tree()
            surface = self.own_foreground()
            image = subprocess.run(self.adb + ['exec-out', 'screencap', '-p'], capture_output=True, check=True, timeout=20).stdout
            assert self.own_foreground() == surface, 'QA surface changed during failure capture'
            (self.out / 'failure-screen.png').write_bytes(image)
            ET.ElementTree(root).write(self.out / 'failure-ui.xml', encoding='utf-8', xml_declaration=True)
            failure_surface = surface
        except Exception:
            pass
        try:
            (self.out / 'failure-runtime.log').write_text(self.call('shell', 'logcat', '-d', '-s', 'AndroidRuntime:E'))
        except Exception:
            pass
        (self.out / 'failure-progress.json').write_text(json.dumps({'section': self.section, 'failureSurface': failure_surface, 'captures': self.captures, 'writes': self.writes}, indent=2) + '\n')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('serial', help='Explicit emulator-NNNN serial; physical phones are rejected')
    parser.add_argument('destination', help='Directory for actual PNG/XML captures and review.json')
    args = parser.parse_args()
    capture = WorkflowCapture(args.serial, args.destination)
    try:
        capture.run()
    except BaseException:
        capture.retain_failure()
        raise


if __name__ == '__main__':
    main()
