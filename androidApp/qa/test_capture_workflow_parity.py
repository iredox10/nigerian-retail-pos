"""Driver boundary and labelled-control helpers; no emulator or screenshot is simulated."""
import pathlib
import tempfile
import unittest
import xml.etree.ElementTree as ET
from unittest.mock import Mock

from capture_workflow_parity import ACTIVITY, PACKAGE, PROCESS, PRACTICE_ACTIVITY, PRACTICE_PROCESS, WorkflowCapture, field_for_label


class WorkflowCaptureSafetyTest(unittest.TestCase):
    def test_physical_serial_is_rejected_before_any_adb_call(self):
        with tempfile.TemporaryDirectory() as directory:
            with self.assertRaises(AssertionError):
                WorkflowCapture('R58M-user-phone', pathlib.Path(directory) / 'must-not-exist')
            self.assertFalse((pathlib.Path(directory) / 'must-not-exist').exists())

    def test_normal_qa_activity_is_not_an_authorized_capture_surface(self):
        with tempfile.TemporaryDirectory() as directory:
            driver = WorkflowCapture('emulator-5554', directory)
            driver.call = Mock(return_value=f'mResumedActivity: ActivityRecord{{ {PACKAGE}/pos.android.MainActivity }}')
            with self.assertRaises(AssertionError):
                driver.own_foreground()
            driver.call.assert_called_once_with('shell', 'dumpsys', 'activity', 'activities')

    def test_foreground_workflow_activity_still_requires_its_isolated_process(self):
        with tempfile.TemporaryDirectory() as directory:
            driver = WorkflowCapture('emulator-5554', directory)
            driver.call = Mock(side_effect=[f'mResumedActivity: ActivityRecord{{ {PACKAGE}/{ACTIVITY} }}', ''])
            with self.assertRaises(AssertionError):
                driver.own_foreground()
            self.assertEqual(('shell', 'pidof', PROCESS), driver.call.call_args.args)

    def test_practice_activity_is_rejected_outside_explicit_practice_phase(self):
        with tempfile.TemporaryDirectory() as directory:
            driver = WorkflowCapture('emulator-5554', directory)
            driver.call = Mock(return_value=f'mResumedActivity: ActivityRecord{{ {PACKAGE}/{PRACTICE_ACTIVITY} }}')
            with self.assertRaises(AssertionError):
                driver.own_foreground()
            driver.call.assert_called_once_with('shell', 'dumpsys', 'activity', 'activities')

    def test_explicit_practice_phase_requires_the_practice_process(self):
        with tempfile.TemporaryDirectory() as directory:
            driver = WorkflowCapture('emulator-5554', directory)
            driver.practice_phase = True
            driver.call = Mock(side_effect=[f'mResumedActivity: ActivityRecord{{ {PACKAGE}/{PRACTICE_ACTIVITY} }}', ''])
            with self.assertRaises(AssertionError):
                driver.own_foreground()
            self.assertEqual(('shell', 'pidof', PRACTICE_PROCESS), driver.call.call_args.args)

    def test_practice_phase_does_not_authorize_the_workflow_activity(self):
        with tempfile.TemporaryDirectory() as directory:
            driver = WorkflowCapture('emulator-5554', directory)
            driver.practice_phase = True
            driver.call = Mock(return_value=f'mResumedActivity: ActivityRecord{{ {PACKAGE}/{ACTIVITY} }}')
            with self.assertRaises(AssertionError):
                driver.own_foreground()
            driver.call.assert_called_once_with('shell', 'dumpsys', 'activity', 'activities')

    def test_verified_surface_identifies_actual_activity_and_process(self):
        with tempfile.TemporaryDirectory() as directory:
            driver = WorkflowCapture('emulator-5554', directory)
            driver.practice_phase = True
            driver.call = Mock(side_effect=[f'mResumedActivity: ActivityRecord{{ {PACKAGE}/{PRACTICE_ACTIVITY} }}', '1234'])
            self.assertEqual({'activity': PRACTICE_ACTIVITY, 'process': PRACTICE_PROCESS}, driver.own_foreground())

    def test_separate_pos_label_selects_only_the_immediately_following_editable_field(self):
        root = ET.fromstring('''<hierarchy><node text="Owner's name" bounds="[32,100][300,140]"/>
          <node class="android.widget.EditText" text="" bounds="[32,152][688,260]"/>
          <node text="Actual cash amount (₦)" bounds="[32,290][400,330]"/>
          <node class="android.widget.EditText" text="" bounds="[32,342][688,450]"/>
          </hierarchy>''')
        self.assertEqual('[32,342][688,450]', field_for_label(root, 'Actual cash amount (₦)').attrib['bounds'])
        self.assertIsNone(field_for_label(root, 'Unknown label'))

    def test_unfocused_labelled_field_stops_before_keyboard_input(self):
        root = ET.fromstring('''<hierarchy><node text="Reason" bounds="[32,100][300,140]"/>
          <node class="android.widget.EditText" text="" enabled="true" focused="false" bounds="[32,152][688,260]"/>
          </hierarchy>''')
        with tempfile.TemporaryDirectory() as directory:
            driver = WorkflowCapture('emulator-5554', directory)
            driver.tree = Mock(return_value=root)
            driver.tap = Mock()
            driver.call = Mock()
            with self.assertRaises(AssertionError): driver.edit('Reason', 'QA-reason')
            driver.tap.assert_called_once()
            driver.call.assert_not_called()

    def test_ambiguous_matching_fields_are_not_guessed(self):
        root = ET.fromstring('''<hierarchy><node text="Reason" bounds="[32,100][300,140]"/>
          <node class="android.widget.EditText" text="" bounds="[32,152][688,260]"/>
          <node class="android.widget.EditText" text="" bounds="[32,152][688,260]"/>
          </hierarchy>''')
        self.assertIsNone(field_for_label(root, 'Reason'))


if __name__ == '__main__':
    unittest.main()
