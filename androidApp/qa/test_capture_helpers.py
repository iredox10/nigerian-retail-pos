"""Exercise navigation without launching an app or connecting to any device."""
import ast
import pathlib
import re
import types
import unittest
from unittest.mock import Mock

SOURCE = pathlib.Path(__file__).with_name('capture_parity.py')

class ToolSearchTest(unittest.TestCase):
    def search(self, start, target, scroll=True):
        position = [start]
        tap = Mock()
        def nodes():
            labels = ['Window ' + str(position[0])]
            if position[0] == target: labels.append('Shop & receipt details')
            return [types.SimpleNamespace(attrib={'text': label, 'bounds': '[28,300][600,500]', 'enabled': 'true'}) for label in labels]
        def call(*args):
            self.assertEqual(('shell', 'input', 'swipe'), args[:3])
            delta = 1 if args[4] == '900' else -1
            position[0] = min(4, max(0, position[0] + delta))
        scope = {'nodes': nodes, 'tap': tap, 'call': Mock(side_effect=call), 'own_foreground': Mock(), 're': re, 'time': types.SimpleNamespace(sleep=lambda _: None)}
        functions = [n for n in ast.parse(SOURCE.read_text()).body if isinstance(n, ast.FunctionDef) and n.name in {'find_text', 'tap_text'}]
        exec(compile(ast.Module(body=functions, type_ignores=[]), str(SOURCE), 'exec'), scope)
        return scope, tap

    def test_finds_tool_below_current_position(self):
        scope, tap = self.search(0, 3)
        scope['tap_text']('Shop & receipt details', scroll=True)
        tap.assert_called_once()

    def test_reverses_at_bottom_to_find_previously_passed_tool(self):
        scope, tap = self.search(4, 2)
        scope['tap_text']('Shop & receipt details', scroll=True)
        tap.assert_called_once()

    def test_missing_tool_stops_without_tapping_another_action(self):
        scope, tap = self.search(0, 9)
        with self.assertRaises(AssertionError): scope['tap_text']('Shop & receipt details', scroll=True)
        tap.assert_not_called()
        self.assertLessEqual(scope['call'].call_count, 12)

    def test_reviewing_restored_selection_does_not_click_it(self):
        scope, tap = self.search(4, 2)
        self.assertEqual('Shop & receipt details', scope['find_text']('Shop & receipt details', scroll=True).attrib['text'])
        tap.assert_not_called()

    def test_plain_navigation_does_not_scroll_or_send_back(self):
        scope, tap = self.search(0, 9)
        with self.assertRaises(AssertionError): scope['tap_text']('Shop & receipt details')
        tap.assert_not_called(); scope['call'].assert_not_called()

class PhotoReasonFocusTest(unittest.TestCase):
    def make_scope(self, movable=True, accepts_text=True, clipped=False, bottom_field=False, fitting_removal=False):
        state={'visible': fitting_removal, 'focused': False, 'text': ''}
        def nodes():
            bounds=('[122,972][598,1070]' if bottom_field else '[122,500][598,600]') if state['visible'] else ('[0,0][0,0]' if clipped else '[122,1100][598,1200]')
            viewport={'class':'android.widget.ScrollView','scrollable':'true','bounds':'[122,168][598,1070]'}
            if fitting_removal:
                # Actual API 35 removal dialog from run 46405235684.
                viewport.update(scrollable='false',bounds='[122,261][598,927]')
                bounds='[122,829][598,927]'
            return [types.SimpleNamespace(attrib=viewport),types.SimpleNamespace(attrib={'class':'android.widget.EditText','bounds':bounds,'enabled':'true','focused':str(state['focused']).lower(),'text':state['text']})]
        def call(*args):
            if args[:3]==('shell','input','swipe') and movable and args[4]=='900': state['visible']=True
            if args[:3]==('shell','input','text') and accepts_text: state['text']=args[3]
        def tap(node): state['focused']=True
        scope={'find_text':Mock(),'nodes':nodes,'call':Mock(side_effect=call),'tap':Mock(side_effect=tap),'own_foreground':Mock(),'hide_keyboard':Mock(),'re':re,'time':types.SimpleNamespace(sleep=lambda _:None)}
        function=next(n for n in ast.parse(SOURCE.read_text()).body if isinstance(n,ast.FunctionDef) and n.name=='photo_reason')
        exec(compile(ast.Module(body=[function],type_ignores=[]),str(SOURCE),'exec'),scope)
        return scope

    def test_scrolls_then_confirms_focus_and_entered_text(self):
        scope=self.make_scope()
        scope['photo_reason']('QA-photo-change')
        scope['tap'].assert_called_once();scope['hide_keyboard'].assert_called_once()
        self.assertTrue(any(c.args[:3]==('shell','input','swipe') for c in scope['call'].call_args_list))

    def test_clipped_field_scrolls_down_from_its_visible_label(self):
        scope=self.make_scope(clipped=True)
        scope['photo_reason']('QA-photo-change')
        scope['tap'].assert_called_once()
        self.assertEqual('900',scope['call'].call_args_list[0].args[4])

    def test_invisible_field_stops_before_typing(self):
        scope=self.make_scope(movable=False)
        with self.assertRaises(AssertionError):scope['photo_reason']('QA-photo-change')
        scope['tap'].assert_not_called();scope['hide_keyboard'].assert_not_called()
        self.assertFalse(any(c.args[:3]==('shell','input','text') for c in scope['call'].call_args_list))

    def test_unaccepted_text_stops_before_save_navigation(self):
        scope=self.make_scope(accepts_text=False)
        with self.assertRaises(AssertionError):scope['photo_reason']('QA-photo-change')
        scope['hide_keyboard'].assert_not_called()

    def test_reason_at_actual_dialog_bottom_is_usable(self):
        scope=self.make_scope(bottom_field=True)
        scope['photo_reason']('QA-photo-change')
        scope['tap'].assert_called_once();scope['hide_keyboard'].assert_called_once()

    def test_fitting_removal_dialog_accepts_reason_without_scrolling(self):
        scope=self.make_scope(fitting_removal=True)
        scope['photo_reason']('QA-unused-photo-removal')
        scope['tap'].assert_called_once();scope['hide_keyboard'].assert_called_once()
        self.assertFalse(any(c.args[:3]==('shell','input','swipe') for c in scope['call'].call_args_list))

class QaShopUnlockTest(unittest.TestCase):
    def scope(self, labels, password=True, fields=1):
        visible=[types.SimpleNamespace(attrib={'text':text}) for text in labels]
        visible += [types.SimpleNamespace(attrib={'class':'android.widget.EditText','password':str(password).lower()}) for _ in range(fields)]
        scope={'nodes':lambda:visible,'tap':Mock(),'call':Mock(),'hide_keyboard':Mock(),'tap_text':Mock(),'time':types.SimpleNamespace(sleep=lambda _:None)}
        function=next(n for n in ast.parse(SOURCE.read_text()).body if isinstance(n,ast.FunctionDef) and n.name=='unlock_qa_shop_if_locked')
        exec(compile(ast.Module(body=[function],type_ignores=[]),str(SOURCE),'exec'),scope)
        return scope

    def test_background_locked_qa_shop_is_opened_before_navigation(self):
        scope=self.scope(['CIParityShop','Owner','Open shop'])
        self.assertTrue(scope['unlock_qa_shop_if_locked']())
        scope['tap'].assert_called_once()
        scope['call'].assert_called_once_with('shell','input','text','CI-only-owner-2026')
        scope['hide_keyboard'].assert_called_once()
        scope['tap_text'].assert_called_once_with('Open shop',scroll=True)

    def test_already_open_shop_receives_no_password_input(self):
        scope=self.scope(['CIParityShop','Stock'],fields=0)
        self.assertFalse(scope['unlock_qa_shop_if_locked']())
        scope['tap'].assert_not_called();scope['call'].assert_not_called()

    def test_other_shop_or_unexpected_form_stops_without_typing(self):
        for labels,password,fields in [(['Other shop','Open shop'],True,1),(['CIParityShop','Open shop'],False,1),(['CIParityShop','Open shop'],True,2)]:
            with self.subTest(labels=labels,password=password,fields=fields):
                scope=self.scope(labels,password,fields)
                with self.assertRaises(AssertionError):scope['unlock_qa_shop_if_locked']()
                scope['tap'].assert_not_called();scope['call'].assert_not_called()

class TabletNavigationTest(unittest.TestCase):
    def check(self, labels, second_row=False):
        scope={'re':re}
        function=next(n for n in ast.parse(SOURCE.read_text()).body if isinstance(n,ast.FunctionDef) and n.name=='assert_tablet_navigation')
        exec(compile(ast.Module(body=[function],type_ignores=[]),str(SOURCE),'exec'),scope)
        nodes=[types.SimpleNamespace(attrib={'text':label,'bounds':f'[{i*180},{720 if second_row and i>2 else 750}][{i*180+150},{740 if second_row and i>2 else 770}]'}) for i,label in enumerate(labels)]
        scope['assert_tablet_navigation'](nodes,800)

    def test_all_labels_fit_one_tablet_row(self):
        self.check(['Sell','Sales','Stock','Customers','Money','More'])

    def test_two_rows_are_rejected_at_tablet_width(self):
        with self.assertRaises(AssertionError): self.check(['Sell','Sales','Stock','Customers','Money','More'],True)

    def test_missing_label_is_not_accepted_as_icon_navigation(self):
        with self.assertRaises(AssertionError): self.check(['Sell','Sales','Stock','Customers','Money'])

if __name__ == '__main__': unittest.main()
