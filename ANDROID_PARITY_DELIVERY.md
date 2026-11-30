# Android parity delivery

30 November 2026. Bridge usable installed-desktop workflows into Android using the existing repositories and financial rules. This does not add core features absent on desktop, activate deferred payment providers, or claim physical/merchant acceptance.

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
- [ ] Complete and inspect the expanded 43-screen workflow walkthrough against final source; retain passing current reports and screenshots.
- [ ] Complete full physical/system-picker, merchant, accessibility and peripheral acceptance separately.

## Retained evidence and current acceptance limits

Source `a5ff8b1` passed **99 native cases on each of API 30, 32 and 35** in [run 46450699020](https://github.com/iredox10/nigerian-retail-pos/actions/runs/46450699020): **297 executions, zero failures, ignored cases or assumptions**. The actual reports are retained for [API 30](artifacts/android-parity/matrix-46450699020-api-30/native-results.json), [API 32](artifacts/android-parity/matrix-46450699020-api-32/native-results.json) and [API 35](artifacts/android-parity/matrix-46450699020-api-35/native-results.json). The [local checkpoint](artifacts/android-parity/local-build-a5ff8b1.json) also records 19 Android JVM, 159 selected desktop output and 31 Python helper tests with zero failures/errors/skips. Its original native status was pending when written; the retained matrix reports supply the subsequent execution evidence.

The [actual offline screen review](artifacts/android-parity/matrix-46450699020-api-35/parity-screens/review.json) records **20 captures**, including rendered tablet navigation, persisted receipt settings/PDF preview, photo adjustment/removal/history and normal-shop isolation. This is bounded receipt/photo/tablet evidence, not completion of the expanded workflow walkthrough.

That run's 43-screen workflow walkthrough stopped at its bundle fixture before the workflow UI: the fixture assumed zero stock while actual stock was 45. The [failure progress](artifacts/android-parity/matrix-46450699020-api-35/workflow-parity/failure-progress.json) records no writes. Fixture correction `bba08d5` reads exact stock. Follow-up [run 46455937746](https://github.com/iredox10/nigerian-retail-pos/actions/runs/46455937746), started from `a8a79cb`, remained pending at this documentation checkpoint. A further close-dialog correction `00d7d8f` pins the original shift and compiled locally; final-source rerun validation remains pending. Earlier successful results are not attributed to these later changes.

Full system-document-picker/camera consent journeys, physical hardware, physical-phone upgrade, merchant first-glance/task research, TalkBack, large-font and keyboard-only acceptance remain unperformed for this delivery. See [BUILD_STATUS.md](BUILD_STATUS.md) and [ANDROID_FEATURE_PARITY.md](ANDROID_FEATURE_PARITY.md) for the broader evidence boundary.

## Delivery rules

Use micro commits by coherent change, with five subagents in waves within the concurrency limit. Root coordinates shared entry points, Gradle, workflow counts and documentation; agents own disjoint editor/test files. Every write reuses tenant/permission/version/idempotency protections and records durable history. Show cash, debt and stock effects separately. File selection or export cancellation must not report success. Ordinary operations work without a server request.

Physical hardware, full system-picker journeys, merchant research, TalkBack/large-font/keyboard/device coverage and Windows upgrade acceptance remain distinct until actually executed. Dispatch images, structured matrix revisions, yield/loss allocation, external-payment refunds, automatic stacking and new branch/accounting schemas are broader shared-core scope, not Android-only parity.
