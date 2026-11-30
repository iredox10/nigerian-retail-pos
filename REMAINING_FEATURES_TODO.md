# Remaining product delivery checklist

Requested 27 November 2026. This is the active full-scope checklist, superseding stale unchecked entries in older dated plans. The complete requirements remain FEATURE_SPECIFICATION.md. A checked code task requires a usable persisted workflow, failure/permission behavior, relevant tests and BUILD_STATUS.md evidence. Provider/hardware/research acceptance stays separate. Do not claim that a stub or mocked response is a live integration.

## 1. Android everyday workflow parity

30 November continuation: bounded Android parity source workflows below are implemented with native repository/platform evidence. Source `a5ff8b1` passed 99 native cases per API 30/32/35 (297 executions, zero failures/skips) in run 46450699020, plus 19 Android JVM, 159 selected desktop output and 31 Python helper cases locally. The actual offline receipt/photo/tablet review retained 20 rendered captures. Those results do not complete the expanded 43-workflow rendered acceptance: its first attempt stopped before workflow UI on a stock-fixture assertion; the corrected follow-up run 46455937746 and later final-source validation remain pending. See [ANDROID_PARITY_DELIVERY.md](ANDROID_PARITY_DELIVERY.md), [ANDROID_FEATURE_PARITY.md](ANDROID_FEATURE_PARITY.md) and [BUILD_STATUS.md](BUILD_STATUS.md). Checked rows describe source completion and bounded native evidence; shared-core, physical, picker, accessibility and merchant acceptance remain separate.

- [x] Reviewed CSV product import, template, bounded UTF-8 reading, row errors, duplicate checks and atomic application.
- [x] Reviewed existing-catalogue CSV update/repricing with version checks and preserved history.
- [x] Supplier edit/archive/restore and contact-history source workflows, with native version/history checks.
- [x] Stable supplier and buying-pack selection during receiving.
- [x] Supplier receipt payment/return history, reviewed return posting, stable-account and historical-name-only dated statements/CSV/PDF.
- [x] Supplier credit-note creation, allocation/reversal/void and preserved financial history.
- [ ] Shared-core additional supplier credit-note evidence attachments; do not equate supplier-invoice attachments with this feature.
- [x] Purchase-order drafts, approval, partial receiving and discrepancies.
- [x] Supplier invoice metadata and retained attachments.
- [x] Multi-item saved stock-count sessions, approval/history/export.
- [x] Repacking recipe editing, review/posting and source-cost/history display using existing shared-core rules.
- [ ] Shared-core yield/loss costing and multi-input allocation; existing repacking does not implement these rules.
- [x] Android price-list editing and explicit checkout application.
- [x] Android minimum-price editing/removal/history, checkout enforcement and manager approval.
- [x] Android promotion editing and explicit line/basket discount application.
- [ ] Shared-core automatic promotion stacking policies.
- [x] Android variant-matrix creation and product family/label corrections with history.
- [ ] Shared-core structured saved-matrix revisions; see section 3.
- [x] Android bundle-definition editing/history and reviewed whole-bundle cash sales.
- [x] Replenishment policy editing and stock analysis/export.
- [x] Android product galleries and crop/rotate controls, including logo/receipt-artwork adjustment.
- [x] Android reviewed bulk product-photo import.
- [x] Customer profile editing/history and dated statements/CSV.
- [x] Android receipt repayment assignments and reasoned assignment reversals/history.
- [x] Android debt write-offs/reinstatement with account reconciliation and appropriate owner/manager authority.
- [x] Android owner contributions/drawings and actual-cash corrections/history.
- [x] Android opening/closing denomination sheets and saved-sheet viewing.
- [x] Android expense evidence selection, immutable replacement/removal/history and original-file export.
- [x] Date-range/product/staff/category reports and CSV output.
- [x] Native PDF report output.
- [x] Android cash exchanges and reviewed credit returns, including prerequisite customer-account correction tools.
- [ ] Shared-core external-payment returns/refund reconciliation and noncash exchanges; these are not currently supported by the desktop/core return APIs. Provider work remains deferred under section 2.
- [x] Receipt style/frame/accent/layout/artwork controls, preview and native rendering source parity.
- [ ] Full desktop/Android appearance comparison and physical printer/media acceptance.
- [x] Confirmed removal of a selected unfinished held sale, preserving active/other drafts and financial records.
- [x] Android current/historical quotation exports and sales invoice/delivery/credit-note output.
- [ ] Shared-core dispatch proof-image storage, history, restore validation and installed-app editors.
- [x] Staff role/active changes, security audit and API30–32 approval/handover parity.
- [x] Offline searchable help, separate-process sample practice and measured/redacted diagnostics with reviewed export.
- [x] Hierarchical Back behavior, selected navigation semantics and adaptive labeled navigation source.
- [ ] Full touch/accessibility/adaptive-navigation acceptance, including TalkBack, large fonts and keyboard-only journeys.
- [x] Opening-cost corrections/history, FIFO source ledger/CSV and configurable current/historical debt ageing.
- [x] Stock/sales/activity search and inclusive WAT filters; reviewed activity export.
- [x] Camera barcode preview decoding with explicit cancellation/unavailable states and code-text preservation.
- [x] Barcode/price label PNG output and native print requests.
- [x] Reviewed owner-money, purchase-order/delivery, stock-receipt/movement, low-stock and payment-assignment/correction CSV exports.
- [ ] Complete expanded 43-workflow rendered acceptance on final source and retain actual passing captures/reports; current corrected rerun is pending.
- [ ] Complete real system-picker/camera consent/export cancellation journeys, physical peripherals and physical-phone upgrade acceptance.
- [ ] Complete merchant first-glance/task research; no merchant usability result is claimed.

## 2. Payment and external services

Live payment-provider work is deferred by the user on 27 November. Do not implement or activate payment initiation, bank/card verification, provider refunds, settlement or provider webhooks in this batch. Existing local/manual money records retain their truthful status. Other non-payment tasks continue.

- [ ] Select actual payment provider and configure private sandbox credentials.
- [ ] Provider initiation/status adapter, authenticated signed webhooks, exact amount/currency/reference checks and idempotent event history.
- [ ] Verified-payment UI and safe retry/recheck; offline manual records remain unconfirmed.
- [ ] Multiple external portions per checkout and allocation across invoices.
- [ ] Provider reversal, original-method refund and dispute states with immutable history.
- [ ] Settlement batches, fees and bank reconciliation.
- [ ] Consented email/SMS/WhatsApp/Telegram messaging, opt-out, durable queues, retries/cancellation and truthful provider delivery.
- [ ] Connected courier integration with authenticated proof/status updates.
- [ ] Activate Resend verification/recovery using the user's verified sender and private key; verify actual inbox delivery.

## 3. Advanced trading and customer accounts

- [ ] Store-credit issuance, ledger, checkout application and reversals.
- [ ] Change-owed liabilities and explicit authorized settlement.
- [ ] Credit/external/store-credit exchanges with original-price and return-limit conservation.
- [ ] Automatic promotions, stacking policy and mixed-basket/non-cash bundles.
- [ ] Quotation conversion to credit/electronic sale; controlled backdating and receipt-number policies.
- [ ] Duplicate customer merge with retained identities/history and additional approval policies.
- [ ] Supplier adjustments/claims/quarantine and variant matrix revisions.
- [ ] Nested packages, multi-input assembly and yield/loss costing.

## 4. Branches, registers and accountability

- [ ] Explicit branches and registers with scoped staff permissions.
- [ ] Independent per-register/per-cashier drawers and controlled custody transfers.
- [ ] Branch stock transfers with send/receive acknowledgement and discrepancy history.
- [ ] Branch-aware cloud schema, migration, permissions and consolidation; sharing a shop is not branch isolation.
- [ ] Blind cash-accountability policies, commission rules and staff performance reports.

## 5. Accounting, tax and privacy

- [ ] Full chart of accounts, balanced double-entry journals, source mappings and corrections.
- [ ] Accounting periods, locks and controlled prior-period corrections.
- [ ] Accrued/recurring/non-cash expenses and owner equity/loan accounts.
- [ ] Complete cost recognition, capitalized landed costs and reliable gross/net profit.
- [ ] Trial balance, balance sheet, profit/loss and accountant exports.
- [ ] Versioned inclusive/exclusive tax settings and exact calculations.
- [ ] Tax invoices/summaries and actual fiscal connector where applicable.
- [ ] Privacy notices, authorized access/export/deletion requests and lawful retention rules.

## 6. Security and distribution

- [ ] Working database/draft encryption, protected device keys, safe existing-data migration and recovery.
- [ ] MFA enrollment/challenge/recovery/revocation and broader session/account closure controls.
- [ ] Production Android signing and secure key provisioning; signed release artifacts and upgrade acceptance.
- [ ] Authenticated signed app-update manifest, download/verification/rollback and user-visible update flow.
- [ ] Threat review, disk-full/interrupted-write/corruption tests and repair/recovery workflow.
- [ ] Low-spec/large-data performance, Windows installation/upgrades, real peripherals and full accessibility.

## 7. Optional business modules and platforms

- [ ] Loyalty points/stamps/redemption with offline conflict rules.
- [ ] Lots, expiry dates and traceable batch movements.
- [ ] Serial numbers, warranties and repair-job history.
- [ ] Returnable-container deposits and settlement ledger.
- [ ] Restaurant tables/tickets/kitchen/recipe consumption.
- [ ] Pharmacy-specific workflows with reviewed requirements.
- [ ] React/TypeScript/TanStack web app with explicit offline behavior and secure sign-in.
- [ ] Native iOS app/platform adapters with shared financial behavior and Apple signing/device acceptance.
- [ ] Regional language support and guided tutorials.

## 8. Release and acceptance evidence

- [x] Existing Windows packaging CI passed, including MSI/EXE generation and native private-file permission checks (25 November run 45624687804).
- [x] Existing cloud release v9, 15-minute GitHub readiness workflow and database backup schedule are deployed/configured.
- [x] Run the current 49-case native suite on isolated API 30, 32 and 35 emulators with no failures/skips.
- [x] Re-establish a passing current native cloud gate after API 35 reachability failures; run 46423662607 passed 52 cases per API, with the earlier failures and successful offline photo evidence preserved. Earlier network causes remain unconfirmed; future exceptions now retain their causes.
- [ ] Update and verify a physical Android installation without clearing existing phone data (emulator was requested for this batch).
- [ ] Actual two-device QR/camera pairing and account recovery journeys.
- [x] Verify actual scheduled readiness-job execution and automatic database-backup completion (28 November evidence).
- [ ] Verify external failure-alert delivery and sustained monitoring cadence.
- [ ] Replacement-machine/domain restore and power-loss drills.
- [ ] Physical printer/scanner/drawer/scale/display matrix and actual Windows installation/upgrade.
- [ ] Merchant first-glance/task testing, TalkBack/screen reader, large fonts and keyboard-only journeys.

## Current implementation batch

30 November source audit: five read-only subagents checked suppliers, catalogue/pricing, customer/cash accounts, trade documents and receipt/help/accessibility against the actual Android and shared sources. This refines implementation scope; it is not new runtime or merchant evidence. Existing supplier editors/statements, receipt controls and bundle sales should be reused rather than rebuilt. Complete bounded Android batches next:

1. Bundle-definition editor/history using `BundleRepository.saveBundle`/`bundleHistory`, with explicit component units, current/fixed price choice, version/reason review and separate sell/manage permissions.
2. Minimum-price editor/removal/history using `MinimumPriceRepository`; retain separately authenticated checkout approvals and settings authority.
3. Customer receipt assignments/reversals, then debt write-off/reinstatement. Assignments move neither cash nor total debt; adjustments require fully reconciled payments and their stronger permission.
4. Supplier receipt payment/return history and reviewed purchase returns using `PurchaseReturnRepository`. Keep original buying-unit meaning, stock effect, debt reduction and actual returned cash separate. Complete contact/restore/stale/denied acceptance for the existing supplier editor.
5. Current/historical quotation PDF/text export with frozen revision/customer/unit terms and permission-checked native document output. Sales invoice/delivery/credit-note output follows separately.

Further bounded batches: reconcile native receipt rendering with desktop typography, thermal sizing and artwork rules; add current searchable Android help, then isolated practice and measured/redacted diagnostics; add selected navigation semantics and hierarchical Back handling before native large-font/TalkBack/adaptive acceptance. Material/yield-loss allocation, structured matrix revisions and dispatch images require shared-core work, not only Android screens. Every batch still needs durable guarded writes, relevant native tests and actual offline rendered evidence; physical/picker/merchant acceptance remains separate.

Latest accepted feature batch: Android main/gallery photo management, crop/rotation, logo/receipt-artwork adjustment and reviewed bulk product-photo import. The earlier CSV/purchasing/count/report wave also has cross-version native evidence; the next bounded batches are listed above. Reuse the desktop's tested repositories and existing light/teal visual roles. For every new workflow: load → explicit edit → review → authorized durable commit → saved result/history. Source reference: design/DESIGN_BRIEF.md, DESIGN_GUIDE.md, design/tokens.json and design/copy.json; form/copy decisions follow Refero's bundled craft guidance. Preserve existing local/cloud authorization boundaries.

27 November checkpoint: the first implementation wave, customer editing/statements, supplier statements, buying rules and invoice evidence compile. Native execution and visual acceptance are still pending, so the corresponding tasks are intentionally unchecked. See BUILD_STATUS.md for the failed CI setup run and corrected runner configuration.

28 November checkpoint: the 45-case API 35 native suite passes, including reviewed staff role/active changes, audit history, receipt PDF centring and transaction rollback. Offline screenshots confirm five new tool entry screens; the receipt save/restart walkthrough still awaits completion. Selected held-draft removal is implemented with a new native regression queued in the 46-case suite. Combined checklist items remain open where their other parts or acceptance checks are unfinished.

28 November setup preference: the user will configure Resend later. Complete and test configuration support without activating recovery or claiming inbox delivery before a verified sender/private credentials exist. Do not request the sender again while continuing unrelated work.

28 November verified checkpoint: source `c45c66c` passed all 49 native cases on each of API 30/32/35 (147 executions), plus the real HTTP/PostgreSQL cloud and Windows CI jobs. Checked Android items above describe implemented, persisted workflows with source/test evidence; full SAF picker journeys, merchant usability, TalkBack and physical peripherals remain separate acceptance work. Heroku v10 is deployed and healthy, with email recovery explicitly unavailable until the user's later Resend setup. The final `742b4d1` matrix passed all three jobs and the 12-screen receipt walkthrough, including offline save/restart and restored design choices. See BUILD_STATUS.md and retained actual reports/screens.

30 November photo checkpoint: main/gallery/history editors and shared image adjustments are source implemented and compile, with a new native gallery regression and QA-only rendered fixture. The photo task remains unchecked until the 50-case emulator matrix and expanded screenshot walkthrough complete. Bulk product-photo import is a separate remaining task; real photo-picker/merchant/hardware acceptance remains unperformed.

30 November bulk-photo checkpoint: bounded real-document review and the contextual bulk-import screen are implemented; 16 Android unit tests, ten automation checks and native-source compilation pass. The 52-case/19-screen matrix is pending. The preceding 50-case suite passed on all three APIs, but its rendered walkthrough failed at a fixed-coordinate automation assertion; actual dialog bounds and a regression now replace that limit. Photo tasks stay unchecked until the rendered continuation is accepted.

30 November accepted photo checkpoint: the complete 19-screen offline walkthrough passed in run `46414417768`, attempt 1, including photo saves/removal/history and return to the unchanged normal shop after guarded owner sign-in. All 14 helper checks pass. Run `46409921020` previously passed all 52 native cases per API; the newer run passed all photo/local cases but had three API 35 hosted-cloud reachability failures, so its overall matrix is not green. The unchanged failed job is being rerun; see BUILD_STATUS.md for retained successes, failures and current status. Full picker, physical-device and merchant/accessibility acceptance stay open.

30 November final acceptance: run `46423662607`, source `7368d7e`, completed all three jobs successfully: 52 native cases each on API 30/32/35 with zero failures/ignored/assumptions, plus the full 19-screen offline receipt/photo/save/restart/isolation walkthrough. Backend/client CI also passed. All five source audits and the next bounded batches are recorded above. Earlier network failures stay retained with their causes unconfirmed; future client exceptions preserve the underlying cause. Full picker, physical-device and merchant/accessibility checks remain open.
