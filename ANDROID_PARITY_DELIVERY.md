# Android parity delivery

1 December 2026. Bridge usable installed-desktop workflows into Android using the existing repositories and financial rules. This does not add core features absent on desktop, activate deferred payment providers, or claim physical/merchant acceptance.

Reference lock: DESIGN_GUIDE.md and design/DESIGN_BRIEF.md remain authoritative. Keep the light canvas, white work surfaces, deep-teal primary action, labeled everyday destinations, contextual More tools and comfortable touch targets. Existing desktop editors supply the workflow reference; Android OperationsDialog/Card/load components supply the rendered target. Refero bundled craft supports persistent labels, explicit units, virtualized lists, review before consequential action, visible focus and truthful loading/error/saved states. No new visual language or external assets.

## Implementation checklist

Checked implementation rows mean the persisted Android source and relevant native assertions are complete for the bounded scope shown. They do not establish every rendered journey, physical interaction or broader shared-core feature.

- [x] Bundle definitions/history; variant creation and family/label corrections; repacking recipes/review/post/history.
- [x] Price-list, minimum-price and promotion editors/history; explicit checkout application and basket discounts.
- [x] Customer receipt assignments/reversals, debt write-off/reinstatement, cash exchanges and reviewed credit returns.
- [x] Supplier receipt payment/return history, reviewed purchase returns, statement output and historical name-only account handling.
- [x] Current/historical quotation and sale-document exports; receipt style/frame/accent/layout/artwork controls and native rendering.
- [x] Owner contributions/drawings/corrections, opening/closing denomination sheets, expense evidence/history/export.
- [x] Offline searchable help, isolated practice, measured/redacted diagnostics, hierarchical Back and selected navigation semantics.
- [x] Opening-cost and FIFO source-ledger exports, configurable/current/historical debt ageing, camera barcode decoding and stock/sales/activity filters.
- [x] Barcode/price label PNG and native print requests; owner-money, purchase-order/delivery and additional stock/payment CSV exports.
- [x] Wire implemented editors into authorized contextual entry points and remove superseded unavailable copy.
- [x] Add native stale/denied/retry/restore and financial-conservation tests; execute the `a5ff8b1` checkpoint on API 30/32/35 and the local JVM/desktop/Python checks below.
- [x] Retain the actual 20-screen offline receipt/photo/tablet checkpoint and reconcile implementation scope in the coverage and remaining-feature documents.
- [x] Complete the expanded 43-screen workflow walkthrough against final source; retain all actual reports/captures and inspect representative saved states and final flows.
- [ ] Complete full physical/system-picker, merchant, accessibility and peripheral acceptance separately.

## Retained evidence and current acceptance limits

[Final run 46618386873](https://github.com/iredox10/nigerian-retail-pos/actions/runs/46618386873), source `ef78ea5`, completed all three jobs successfully. Application and QA-fixture code is equivalent to `437e7ab`; the final change is to the walkthrough driver. **99 native cases per API 30/32/35 passed** (297 executions, zero failures/ignored/assumptions). Actual reports: [API 30](artifacts/android-parity/matrix-46618386873-api-30/native-results.json), [API 32](artifacts/android-parity/matrix-46618386873-api-32/native-results.json), [API 35](artifacts/android-parity/matrix-46618386873-api-35/native-results.json).

The [43-screen workflow review](artifacts/android-parity/matrix-46618386873-api-35/workflow-parity/review.json) verifies all five reviewed writes by visible history, real practice entry/exit and temporary-cache cleanup with Wi-Fi/mobile data disabled. All actual PNG/XML captures are retained. The [20-screen receipt/photo/tablet review](artifacts/android-parity/matrix-46618386873-api-35/parity-screens/review.json) also passed, giving **63 actual offline captures**. Representative saved-state and final-flow images were visually inspected; this does not establish merchant comprehension or every UI edge case.

The [dated local reports and APK hashes](artifacts/android-parity/local-final-build.json) record 19 Android JVM, 159 selected desktop output and 32 Python helper tests without failures/errors/skips. BUILD_STATUS.md retains earlier failed evidence and the corresponding corrections.

Full system-document-picker/camera consent journeys, physical hardware, physical-phone upgrades, merchant first-glance/task research, TalkBack, large-font and keyboard-only acceptance remain unperformed. The regular development APK is built, and production signing/distribution remain separate. See [BUILD_STATUS.md](BUILD_STATUS.md) and [ANDROID_FEATURE_PARITY.md](ANDROID_FEATURE_PARITY.md) for the evidence boundary.

## Delivery rules

Use micro commits by coherent change, with five subagents in waves within the concurrency limit. Root coordinates shared entry points, Gradle, workflow counts and documentation; agents own disjoint editor/test files. Every write reuses tenant/permission/version/idempotency protections and records durable history. Show cash, debt and stock effects separately. File selection or export cancellation must not report success. Ordinary operations work without a server request.

Physical hardware, full system-picker journeys, merchant research, TalkBack/large-font/keyboard/device coverage and Windows upgrade acceptance remain distinct until actually executed. Dispatch images, structured matrix revisions, yield/loss allocation, external-payment refunds, automatic stacking and new branch/accounting schemas are broader shared-core scope, not Android-only parity.
