"""Driver boundary and labelled-control helpers; no emulator or screenshot is simulated."""
import pathlib
import tempfile
import unittest
import xml.etree.ElementTree as ET
from unittest.mock import Mock

from capture_workflow_parity import ACTIVITY, PACKAGE, PROCESS, WorkflowCapture, field_for_label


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

    def test_separate_pos_label_selects_only_the_immediately_following_editable_field(self):
        root = ET.fromstring('''<hierarchy><node text="Owner's name" bounds="[32,100][300,140]"/>
          <node class="android.widget.EditText" text="" bounds="[32,152][688,260]"/>
          <node text="Actual cash amount (₦)" bounds="[32,290][400,330]"/>
          <node class="android.widget.EditText" text="" bounds="[32,342][688,450]"/>
          </hierarchy>''')
        self.assertEqual('[32,342][688,450]', field_for_label(root, 'Actual cash amount (₦)').attrib['bounds'])
        self.assertIsNone(field_for_label(root, 'Unknown label'))

    def test_ambiguous_matching_fields_are_not_guessed(self):
        root = ET.fromstring('''<hierarchy><node text="Reason" bounds="[32,100][300,140]"/>
          <node class="android.widget.EditText" text="" bounds="[32,152][688,260]"/>
          <node class="android.widget.EditText" text="" bounds="[32,152][688,260]"/>
          </hierarchy>''')
        self.assertIsNone(field_for_label(root, 'Reason'))


if __name__ == '__main__':
    unittest.main()
