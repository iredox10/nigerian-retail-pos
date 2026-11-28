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

if __name__ == '__main__': unittest.main()
