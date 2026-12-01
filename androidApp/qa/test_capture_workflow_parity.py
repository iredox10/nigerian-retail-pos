"""Driver boundary and labelled-control helpers; no emulator or screenshot is simulated."""
import pathlib
import tempfile
import unittest
import xml.etree.ElementTree as ET
from unittest.mock import Mock

from capture_workflow_parity import ACTIVITY, PACKAGE, PROCESS, PRACTICE_ACTIVITY, PRACTICE_PROCESS, WorkflowCapture, field_for_label, scroll_gesture, field_inside_scroll_viewports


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

    def test_scroll_stays_inside_actual_bundle_dialog_viewport_above_footer(self):
        # Bounds from the first actual API35 bundle-edit failure capture.
        root = ET.fromstring('<hierarchy><node class="android.widget.ScrollView" scrollable="true" bounds="[122,168][598,965]"/></hierarchy>')
        x1,y1,x2,y2 = map(int, scroll_gesture(root, 1))
        self.assertEqual(360,x1); self.assertEqual(x1,x2)
        self.assertTrue(168 < y2 < y1 < 965)
        self.assertEqual((str(x2),str(y2),str(x1),str(y1)),scroll_gesture(root,-1))

    def test_clipped_bundle_field_is_not_actionable_behind_dialog_footer(self):
        root = ET.fromstring('<hierarchy><node class="android.widget.ScrollView" bounds="[122,168][598,965]"><node class="android.widget.EditText" bounds="[122,934][598,1007]"/></node></hierarchy>')
        field = list(root.iter('node'))[-1]
        self.assertFalse(field_inside_scroll_viewports(root,field))
        field.set('bounds','[122,700][598,800]')
        self.assertTrue(field_inside_scroll_viewports(root,field))

    def test_csv_outer_viewport_wins_over_horizontal_chips_and_nested_preview(self):
        root = ET.fromstring('<hierarchy><node scrollable="true" bounds="[32,220][688,1220]"><node scrollable="true" bounds="[32,440][688,536]"/><node scrollable="true" bounds="[32,650][688,990]"/></node></hierarchy>')
        _,start,_,end = map(int,scroll_gesture(root,1))
        self.assertEqual(1020,start);self.assertEqual(520,end)

    def test_practice_goods_scroll_excludes_horizontal_filters_in_small_viewport(self):
        # Vertical bounds from the actual practice-mode failure; the soap is below the fold.
        root = ET.fromstring('<hierarchy><node class="android.widget.HorizontalScrollView" scrollable="true" bounds="[28,706][692,866]"/><node class="android.view.View" scrollable="true" bounds="[28,811][692,923]"/></hierarchy>')
        x1,start,x2,end = map(int,scroll_gesture(root,1))
        self.assertEqual(360,x1);self.assertEqual(x1,x2)
        self.assertTrue(811 < end < start < 923)

    def test_no_scroll_container_never_generates_a_guessed_gesture(self):
        self.assertIsNone(scroll_gesture(ET.fromstring('<hierarchy/>'),1))

    def test_ambiguous_matching_fields_are_not_guessed(self):
        root = ET.fromstring('''<hierarchy><node text="Reason" bounds="[32,100][300,140]"/>
          <node class="android.widget.EditText" text="" bounds="[32,152][688,260]"/>
          <node class="android.widget.EditText" text="" bounds="[32,152][688,260]"/>
          </hierarchy>''')
        self.assertIsNone(field_for_label(root, 'Reason'))


if __name__ == '__main__':
    unittest.main()
