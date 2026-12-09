# Contribution Ledger - Deployment and Acceptance

This replaces the old `google-sheet-sync.gs` row logger with a contribution ledger.
The Android app posts each incoming M-PESA payment; the script matches the sender,
allocates the money to their oldest unpaid Sunday slot, and rebuilds the month tabs
and summary.

**Do this on a copy of the live spreadsheet first.** Verify the checklist, then repeat
on the live sheet. Keep the old deployment until the new one passes.

## 1. Back up

1. Open the spreadsheet.
2. `File > Make a copy` and name it e.g. `Chama ledger - test`.
3. On the live sheet, note `File > Version history` so you can restore.

## 2. Install the script

1. In the spreadsheet: `Extensions > Apps Script`.
2. Delete the old `google-sheet-sync.gs` content (or the whole file).
3. Create a file named `contribution-ledger.gs` and paste
   `apps-script/contribution-ledger.gs`.
4. Open `Project Settings` and set the time zone to
   `(GMT+3) Nairobi`.
5. In `contribution-ledger.gs`, change:

   ```js
   var SHARED_SECRET = 'change-me-to-a-long-random-secret';
   ```

   Use a long random value. The same value goes into the Android app.
6. If you use the manifest, open `appsscript.json` in the editor
   (`Project Settings > Show "appsscript.json" manifest file in editor`) and paste
   the contents of `apps-script/appsscript.json`. It sets `Africa/Nairobi` and
   allows anonymous web-app access.

## 3. Create the tabs

1. Save the project.
2. In the Apps Script editor, select `setup` and press `Run`.
3. Approve the permissions (Sheets, triggers, and web app access as prompted).
4. Return to the spreadsheet. You should see:
   - `README`
   - `Config`
   - `Members`
   - `Identities`
   - `Payments`
   - `MoneyOut`
   - `Allocations`
   - `Unmatched`
   - `Summary`
   - the current `YYYY-MM` month tab

Do not type in the `YYYY-MM` tabs or `Unmatched`; they are formula views.

## 4. Members

Preferred: paste the member list into `Members` before importing, so IDs stay stable.

Required columns:

| Member ID | Display name | Status | Joined | Left | Full phone | Notes |
|---|---|---|---|---|---|---|
| M001 | Sarah Mwangi | Active | 2026-10-04 | | | |

- `Member ID` is yours to choose; `M001`, `M002`, ... is conventional.
- `Display name` should be how you want it shown. A parenthetical alias is useful,
  e.g. `Sarah Mwangi (Princess)`.
- `Joined` is the first month the member is expected to contribute. For the founding
  group use `2026-10-04` (the first Sunday of the ledger).
- `Left` is optional.
- `Full phone` is optional. If you have the number, matching becomes name + number.
  It is only used for matching; raw SMS is still stored on `Payments`.
- `Status` should be `Active` unless the member has left.

If you skip this step, `Import October totals` creates a member for each unique name
it finds. Review the generated `Member ID`s afterwards, because they are assigned in
tab order.

## 5. Import October 2026 totals

The October tab can be a contribution matrix or a simple table. The importer looks
for a header row containing a name column and a total/amount column, or a name column
plus week/date/amount columns.

1. Make sure the October tab is named `October` (recommended).
2. Leave `Config > Ledger start month` at `2026-10` for this import.
3. Menu: `Contribution ledger > Import October totals`.
4. The script creates one synthetic payment per member, e.g.
   `IMPORT-2026-10-M001`, for the October total, and allocates it to October slots.
5. Open `Summary` and each October member row. The expected October target is
   `4 Sundays x 50 = 200` per active member.

The import is safe to re-run: the `IMPORT-...` receipts are skipped if they already
exist. Ambiguous names are skipped and reported in the dialog.

## 6. Import the old Income tab from November

The old script's `Income` tab has columns:

`Logged at, Sender, Amount (KES), Provider, Sender phone, Receipt, Transaction time`

1. Menu: `Contribution ledger > Import old Income tab...`.
2. Accept the default start date. It is the first day of the month after the ledger
   start month, i.e. `2026-11-01`.
3. The importer skips any receipt already in `Payments`; re-running is safe.
4. Blank legacy receipts get a stable `LEGACY-...` receipt so they can still import.

Do **not** import October rows here if you already used `Import October totals`, or
October will be counted twice.

## 7. Deploy the web app

1. In Apps Script: `Deploy > Manage deployments`.
2. If this project already has the old deployment, edit it:
   - `Select type > Web app`
   - `Execute as: Me`
   - `Who has access: Anyone`
   - `Version: New version`
   - `Deploy`
   This keeps the same `/exec` URL. Otherwise create a new deployment.
3. Copy the `.../exec` URL. Do not use the `/dev` URL.
4. The endpoint is public but requires the shared secret in every request.

## 8. Android app

1. Open `Settings > Google Sheet Sync`.
2. Paste the `/exec` URL and the same `SHARED_SECRET`.
3. Press `Test connection`. Expected:
   `Test request accepted. The script is reachable.`
4. Press `Save`.
5. Turn on `Sync money in` for contributions and/or `Sync money out` for expenses.
   Money out is written to the `MoneyOut` tab; money in goes to the contribution ledger.
6. Make sure the dedicated M-PESA line is the tracked line.
7. To add context to an outgoing transaction, open it in the app, type a purpose
   under "What was this for?" and save. The matching `MoneyOut` row is updated by receipt.

The `Summary` tab shows total Collected, total Sent, and Remaining (Collected - Sent),
plus per-month Sent/Remaining columns. The test request does not create a sheet row.

## 9. Daily maintenance

In the spreadsheet:

```text
Contribution ledger > Install daily maintenance
```

This creates one trigger that runs `dailyMaintenance` every morning. It ensures the
current month tab exists and rebuilds `Summary`.

## 10. Acceptance tests

Use the **test** spreadsheet. A fake payment can be posted with `curl` (replace
`Sarah Mwangi` with a member from your `Members` tab):

```bash
curl -L -X POST 'https://script.google.com/macros/s/REPLACE/exec' \
  -H 'Content-Type: application/json' \
  -d '{
    "token": "REPLACE_WITH_SECRET",
    "receiptNumber": "TEST-0001",
    "sender": "Sarah Mwangi",
    "senderPhone": "0702***507",
    "amount": 50,
    "provider": "M-PESA",
    "timestamp": 1792929600000,
    "rawSms": "test payment"
  }'
```

Expected:

- Response has `"ok": true`, a `memberId`, and an `allocations` entry.
- A row appears in `Payments` with `Status = Allocated`.
- The matching `YYYY-MM` tab shows `50` in the oldest unpaid slot.
- `Summary` collected total increases by 50.
- Re-posting the same `receiptNumber` returns `"duplicate": true` and does not add
  another allocation.

Other checks:

- Post a name that matches nobody. It appears in `Unmatched` with `Status = Unmatched`.
- Select that row on `Unmatched`, run `Contribution ledger > Resolve unmatched row`,
  enter the Member ID. The row disappears from `Unmatched`, the member is assigned,
  and the name/number is learned in `Identities`.
- Post 250 to a member who has no October payment. It should fill October's four
  slots (200), then the first November slot (50).
- Post an amount larger than the remaining capacity (for example 5,000). Amounts
  beyond the prepay cap (default 12 months) stay as `Needs review` and are reported
  in the response `remaining`.
- Run `Rebuild month tabs` and `Rebuild summary`; values should not change.
- Check `Config > Prepay max months`. If you change it, rebuild the month tabs.

## 11. Cutover and rollback

1. Confirm the test sheet passes the checklist.
2. Repeat sections 1-9 on the live sheet, using the live October/Income tabs.
3. Keep the old deployment and old `Income` tab for at least a month.
4. Rollback: redeploy the old `google-sheet-sync.gs` version, restore the Android
   app URL if it changed, and use `File > Version history` to restore the sheet.

## 12. Rules and manual corrections

- `Summary` is authoritative. Month tabs are convenience views; their expected
  footer uses the currently active member count, while `Summary` applies
  Joined/Left/Inactive.
- `Config` controls `Weekly amount (KES)`, `Ledger start month`,
  `Ledger start Sunday`, and `Prepay max months`. `Timezone` and `Currency` are
  informational; the script uses the Apps Script project and spreadsheet time zone.
- A slot is full at 50 by default. A partial slot is allowed; the next payment tops
  it up before moving on.
- Payments are allocated to the oldest unpaid slot first, regardless of the payment
  date. `Days late` only records timing.
- To reverse a wrong allocation, set `Reversed` to `Yes` on the relevant
  `Allocations` row, run `Rebuild month tabs`, then select the payment row on
  `Payments` and run `Resolve unmatched row` to reallocate the remainder. To move a
  payment to a different member, also clear that payment's `Member ID` cell first.
  Do not delete rows; the audit trail matters.
- Do not edit `Payments` or `Allocations` unless you understand the formulas. If you
  do, rebuild the month tabs and summary afterwards.

## 13. Privacy and security

- `Payments` contains raw SMS text and phone numbers. Keep the spreadsheet private;
  do not share that tab. The `Unmatched` tab mirrors those rows. `Members` and
  `Identities` can also contain phone numbers.
- The web app is reachable by anyone with the URL, but every request must include the
  shared secret. Treat the URL and secret as passwords.
- Rotate the secret by changing `SHARED_SECRET`, deploying a new version, and updating
  the Android app.
- The endpoint code only writes to the ledger tabs; it does not expose other sheets.

## 14. Troubleshooting

| Symptom | Fix |
|---|---|
| `Missing tab "..."` | Run `Contribution ledger > Setup / repair sheets`. |
| `Test connection` says unauthorized | The app secret and `SHARED_SECRET` do not match. |
| Response says `secret-not-configured` | Replace the default `SHARED_SECRET`, deploy a new version, and update the app. |
| Test says the script is unreachable | Use the `/exec` URL, redeploy, and check `Who has access: Anyone`. |
| `Script function not found: doPost` | The deployment points at a version without the new file, or the file name was not saved. Deploy a new version. |
| Month tab stays at zero | Check `Allocations` has rows for that member and slot date; then `Rebuild month tabs`. |
| Dates look one day off | Set the Apps Script project time zone and spreadsheet time zone to `Africa/Nairobi`. |
| `Prepay cap` reached | Increase `Config > Prepay max months` if intended, then rebuild month tabs. |
| Old Income import imported nothing | Check the sheet name is `Income` and the header row contains Receipt, Sender, and Amount. |
