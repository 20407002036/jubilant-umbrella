/**
 * Contribution ledger for the chama (Google Apps Script, bound to the sheet).
 *
 * The Android app POSTs incoming M-PESA payments here. Each payment is matched
 * to a member, then allocated to that member's oldest unpaid Sunday slot. The
 * YYYY-MM tabs are formula views over Allocations; only Payments and
 * Allocations are written by this script.
 *
 * Quick start (see apps-script/SETUP.md for the full checklist):
 *   1. Open the target spreadsheet -> Extensions -> Apps Script.
 *   2. Delete the old google-sheet-sync.gs code and paste this file.
 *   3. Change SHARED_SECRET below to a long random value.
 *   4. Project Settings -> Time zone: (GMT+3) Nairobi.
 *   5. Run setup() once from the editor to authorise.
 *   6. Use the "Contribution ledger" menu in the sheet to import October and
 *      deploy the web app.
 */

var SHARED_SECRET = 'change-me-to-a-long-random-secret';

var TIMEZONE = 'Africa/Nairobi';
var WEEKLY_DEFAULT = 50;
var LEDGER_START_MONTH_DEFAULT = '2026-10';
var PREPAY_MAX_MONTHS_DEFAULT = 12;
var OCTOBER_IMPORT_MONTH = '2026-10';

var MONTH_KEY_RE = /^\d{4}-(0[1-9]|1[0-2])$/;

var TABS = {
  readme: 'README',
  config: 'Config',
  members: 'Members',
  identities: 'Identities',
  payments: 'Payments',
  expenses: 'MoneyOut',
  allocations: 'Allocations',
  review: 'Unmatched',
  summary: 'Summary'
};

var MEMBER_HEADERS = [
  'Member ID', 'Display name', 'Status', 'Joined', 'Left', 'Full phone', 'Notes'
];

var IDENTITY_HEADERS = [
  'Identity ID', 'Member ID', 'Normalised name', 'Masked number', 'Full number', 'Source', 'Confidence'
];

var PAYMENT_HEADERS = [
  'Receipt (M-Pesa code)', 'Paid at', 'Amount', 'Sender name (raw)', 'Sender number (masked)',
  'Member ID', 'Match confidence', 'Provider', 'Raw SMS', 'Allocated', 'Status', 'Note'
];

var EXPENSE_HEADERS = [
  'Receipt', 'Paid at', 'Amount', 'Type', 'Recipient', 'Category', 'Purpose',
  'Provider', 'Balance', 'Fee', 'SIM slot', 'Raw SMS', 'Last synced at', 'Status'
];

var ALLOCATION_HEADERS = [
  'Allocation ID', 'Receipt', 'Member ID', 'Slot date (Sunday)', 'Month key', 'Week no',
  'Amount', 'Days late', 'Reversed'
];

var REVIEW_HEADERS = PAYMENT_HEADERS;

/* ------------------------------------------------------------------ */
/* Web app entry points                                               */
/* ------------------------------------------------------------------ */

function doGet() {
  return json_({
    ok: true,
    service: 'contribution-ledger',
    time: new Date().toISOString()
  });
}

function doPost(e) {
  var lock = LockService.getScriptLock();
  var locked = false;
  try {
    lock.waitLock(30000);
    locked = true;

    var body = parseBody_(e);
    if (!body) return json_({ ok: false, error: 'invalid-json' });

    if (SHARED_SECRET === 'change-me-to-a-long-random-secret') {
      return json_({ ok: false, error: 'secret-not-configured' });
    }

    if (String(body.token || '') !== SHARED_SECRET) {
      return json_({ ok: false, error: 'unauthorized' });
    }

    // The app's "Test connection" button only checks the URL and secret.
    if (body.test === true || body.test === 'true') {
      return json_({ ok: true, test: true });
    }

    ensureSetup_();

    var amount = round2_(toNumber_(body.amount));
    if (!(amount > 0)) return json_({ ok: false, error: 'invalid-amount' });

    var paidAt = parseTimestamp_(body.timestamp);
    var receipt = String(body.receiptNumber || '').trim();
    if (!receipt) {
      receipt = 'AUTO-' + paidAt.getTime() + '-' + Math.round(amount * 100);
    }
    // Expense rows go to their own tab and never enter member allocation.
    // Accept both an explicit kind and a non-RECEIVED transaction type so older
    // clients that only send `type` still route correctly.
    var bodyType = String(body.type || '').trim();
    var isExpense = String(body.kind || '').toLowerCase() === 'expense' ||
      (bodyType !== '' && bodyType !== 'RECEIVED');

    var payload = {
      receipt: receipt,
      paidAt: paidAt,
      amount: amount,
      provider: String(body.provider || '').trim() || 'M-PESA',
      rawSms: String(body.rawSms || ''),
      sender: String(body.sender || 'Unknown sender').trim(),
      phone: String(body.senderPhone || '').trim()
    };

    if (isExpense) {
      payload.type = bodyType || 'EXPENSE';
      payload.recipient = String(body.recipient || payload.sender).trim();
      payload.category = String(body.category || 'Uncategorized').trim();
      payload.note = String(body.note || '').trim();
      payload.balance = toNumber_(body.balance);
      payload.fee = toNumber_(body.fee);
      payload.simSlot = toNumber_(body.simSlot);
    }

    var result;

    if (isExpense) {
      result = ingestExpense_(payload);
    } else {
      var receiptsIndex = buildReceiptIndex_();
      if (receiptsIndex[receipt]) {
        // A retry after a partial write. Repair rather than duplicate.
        result = repairPayment_(receiptsIndex[receipt], payload, receiptsIndex);
      } else {
        result = ingestPayment_(payload, receiptsIndex, {});
      }

      (result.allocations || []).forEach(function (a) {
        if (a && a.month) ensureMonthTab_(a.month);
      });
      ensureMonthTab_(currentMonthKey_());
    }

    rebuildSummary_();
    SpreadsheetApp.flush();

    var response = {
      ok: true,
      kind: isExpense ? 'expense' : 'income',
      duplicate: !!result.duplicate,
      receipt: receipt,
      memberId: result.memberId || null,
      match: result.match || null,
      status: result.status || null,
      allocations: result.allocations || [],
      remaining: result.remaining || 0
    };
    return json_(response);
  } catch (err) {
    // Let the app retry. Receipt deduplication and repair make retries safe.
    return json_({ ok: false, error: String(err), retry: true });
  } finally {
    if (locked) lock.releaseLock();
  }
}

/* ------------------------------------------------------------------ */
/* Sheet menu                                                         */
/* ------------------------------------------------------------------ */

function onOpen() {
  var ui = SpreadsheetApp.getUi();
  ui.createMenu('Contribution ledger')
    .addItem('Setup / repair sheets', 'setup')
    .addSeparator()
    .addItem('Import October totals', 'importOctober')
    .addItem('Import old Income tab...', 'importIncomeTab')
    .addSeparator()
    .addItem('Rebuild month tabs', 'rebuildMonthTabs')
    .addItem('Rebuild summary', 'rebuildSummaryMenu')
    .addItem('Resolve unmatched row', 'resolveUnmatched')
    .addSeparator()
    .addItem('Install daily maintenance', 'installTriggers')
    .addToUi();
}

function setup() {
  setupInternal_();
  rebuildSummary_();
  SpreadsheetApp.flush();
  alert_('Setup complete',
    'Tabs are ready.\n\nNext: import October totals, then deploy the web app and paste its /exec URL into the Android app.');
}

function rebuildSummaryMenu() {
  ensureSetup_();
  rebuildSummary_();
  SpreadsheetApp.flush();
  alert_('Summary rebuilt', 'The Summary tab now reflects the latest allocations.');
}

function rebuildMonthTabs() {
  if (!confirm_('Rebuild month tabs?',
    'This rewrites every YYYY-MM tab from Allocations. Manual edits on those tabs will be lost.')) {
    return;
  }
  ensureSetup_();
  rebuildAllMonthTabs_();
  rebuildSummary_();
  SpreadsheetApp.flush();
  alert_('Month tabs rebuilt', 'Rebuilt all existing month tabs and ensured ' + currentMonthKey_() + '.');
}

/* ------------------------------------------------------------------ */
/* Setup                                                              */
/* ------------------------------------------------------------------ */

function setupInternal_() {
  var ss = getSpreadsheet_();
  ss.setSpreadsheetTimeZone(TIMEZONE);

  ensureSheet_(TABS.readme, null);
  writeReadme_();

  ensureSheet_(TABS.config, ['Key', 'Value']);
  seedConfig_();

  ensureSheet_(TABS.members, MEMBER_HEADERS);
  ensureSheet_(TABS.identities, IDENTITY_HEADERS);
  ensureSheet_(TABS.payments, PAYMENT_HEADERS);
  ensureSheet_(TABS.expenses, EXPENSE_HEADERS);
  ensureSheet_(TABS.allocations, ALLOCATION_HEADERS);
  ensureSheet_(TABS.review, REVIEW_HEADERS);

  if (!ss.getSheetByName(TABS.summary)) ss.insertSheet(TABS.summary);

  seedMemberIdentities_();
  ensureReviewView_();
  ensureMonthTab_(currentMonthKey_());

  SpreadsheetApp.flush();
}

function ensureSetup_() {
  var ss = getSpreadsheet_();
  var required = [
    TABS.config, TABS.members, TABS.identities, TABS.payments, TABS.expenses,
    TABS.allocations, TABS.review, TABS.summary
  ];
  for (var i = 0; i < required.length; i++) {
    if (!ss.getSheetByName(required[i])) {
      setupInternal_();
      return;
    }
  }
}

function ensureSheet_(name, headers) {
  var ss = getSpreadsheet_();
  var sheet = ss.getSheetByName(name);
  if (!sheet) sheet = ss.insertSheet(name);

  if (sheet.getLastRow() === 0 && headers && headers.length) {
    sheet.getRange(1, 1, 1, headers.length).setValues([headers]);
    sheet.setFrozenRows(1);
    sheet.getRange(1, 1, 1, headers.length)
      .setFontWeight('bold')
      .setFontColor('#FFFFFF')
      .setBackground('#0F766E');
  }
  return sheet;
}

function seedConfig_() {
  var sheet = getSheet_(TABS.config);
  var lastRow = sheet.getLastRow();
  var values = lastRow > 0
    ? sheet.getRange(1, 1, lastRow, 2).getValues()
    : [];

  var keys = {};
  var weeklyRow = -1;
  var prepayRow = -1;
  var startMonthRow = -1;
  var startSundayRow = -1;
  var configuredStartMonth = '';
  var configuredStartSunday = '';
  var configuredPrepay = null;

  values.forEach(function (row, i) {
    var key = String(row[0] || '').trim().toLowerCase();
    if (!key) return;
    keys[key] = true;

    if (weeklyRow < 0 && /weekly/.test(key) && toNumber_(row[1]) > 0) {
      weeklyRow = i + 1;
    }
    if (prepayRow < 0 && /prepay/.test(key) && toNumber_(row[1]) > 0) {
      prepayRow = i + 1;
      configuredPrepay = toNumber_(row[1]);
    }
    if (/start month/.test(key)) {
      var monthValue = row[1] instanceof Date
        ? monthKey_(row[1])
        : String(row[1] == null ? '' : row[1]).trim();
      if (!MONTH_KEY_RE.test(monthValue)) {
        var parsedMonth = parseDate_(monthValue);
        if (parsedMonth) monthValue = monthKey_(parsedMonth);
      }
      if (MONTH_KEY_RE.test(monthValue)) {
        configuredStartMonth = monthValue;
        if (startMonthRow < 0) startMonthRow = i + 1;
      }
    }
    if (/start sunday/.test(key)) {
      var sundayValue = dateKey_(row[1]);
      if (sundayValue) {
        configuredStartSunday = sundayValue;
        if (startSundayRow < 0) startSundayRow = i + 1;
      }
    }
  });

  if (weeklyRow > 0 && !keys['weekly amount (kes)']) {
    var weeklyValue = toNumber_(values[weeklyRow - 1][1]);
    sheet.getRange(weeklyRow, 1, 1, 2)
      .setValues([['Weekly amount (KES)', weeklyValue]]);
    keys['weekly amount (kes)'] = true;
  }
  if (prepayRow > 0 && configuredPrepay != null && !keys['prepay max months']) {
    sheet.getRange(prepayRow, 1, 1, 2)
      .setValues([['Prepay max months', configuredPrepay]]);
    keys['prepay max months'] = true;
  }
  if (startMonthRow > 0 && configuredStartMonth && !keys['ledger start month']) {
    sheet.getRange(startMonthRow, 1, 1, 2)
      .setValues([['Ledger start month', configuredStartMonth]]);
    keys['ledger start month'] = true;
  }
  if (startSundayRow > 0 && configuredStartSunday && !keys['ledger start sunday']) {
    sheet.getRange(startSundayRow, 1, 1, 2)
      .setValues([['Ledger start Sunday', configuredStartSunday]]);
    keys['ledger start sunday'] = true;
  }

  var startMonth = configuredStartMonth || LEDGER_START_MONTH_DEFAULT;
  var startSunday = configuredStartSunday || dateKey_(firstSundayOfMonthKey_(startMonth));

  var rows = [
    ['Weekly amount (KES)', WEEKLY_DEFAULT],
    ['Contribution day', 'Sunday'],
    ['Slot month rule', 'Month of the Sunday'],
    ['Allocation rule', 'Oldest unpaid slot first'],
    ['Partial slots allowed', 'Yes'],
    ['Prepay max months', PREPAY_MAX_MONTHS_DEFAULT],
    ['Ledger start month', startMonth],
    ['Ledger start Sunday', startSunday],
    ['Timezone', TIMEZONE],
    ['Currency', 'KES']
  ];

  rows.forEach(function (row) {
    if (!keys[String(row[0]).toLowerCase()]) sheet.appendRow(row);
  });
}

function writeReadme_() {
  var sheet = getSheet_(TABS.readme);
  sheet.clear();
  sheet.setHiddenGridlines(true);

  var rows = [
    ['Contribution Ledger'],
    [''],
    ['How it works'],
    ['Incoming M-PESA payments on the tracked line are posted by the Android app to this sheet.'],
    ["Each payment is matched to a member and allocated to that member's oldest unpaid Sunday slot."],
    ['A slot is 50 KES by default. A month target is the number of Sundays x the weekly amount.'],
    ['The Summary tab is authoritative. The YYYY-MM tabs (for example 2026-10) are formula views. Do not type in them.'],
    [''],
    ['Quick start'],
    ['1. Contribution ledger > Setup / repair sheets'],
    ['2. Contribution ledger > Import October totals'],
    ['3. Contribution ledger > Import old Income tab... (start from 2026-11-01)'],
    ['4. Deploy this Apps Script as a web app: Execute as Me, Who has access: Anyone.'],
    ['5. In the Android app: Settings > Google Sheet Sync. Paste the /exec URL and the same SHARED_SECRET.'],
    ['6. Press "Test connection", then Save. Turn "Sync money in" and/or "Sync money out" on.'],
    [''],
    ['Money out'],
    ['Outgoing M-PESA messages on the tracked line are written to the MoneyOut tab (no member allocation).'],
    ['Open a transaction in the app and type its purpose; the matching MoneyOut row is updated by receipt.'],
    ['Summary shows total Collected, total Sent, and Remaining (Collected - Sent).'],
    [''],
    ['Resolving unknown senders'],
    ["Select the sender's row on the Unmatched tab, then run Contribution ledger > Resolve unmatched row."],
    ['Enter the Member ID from the Members tab. The script learns the name + masked number for next time.'],
    [''],
    ['Changing the rules'],
    ['Edit Config: Weekly amount (KES), Ledger start month, Ledger start Sunday, Prepay max months.'],
    ['After adding, renaming, or changing a member status/Joined/Left, run Rebuild month tabs.'],
    [''],
    ['Privacy'],
    ['The Payments tab stores raw SMS text. Payments, Members, and Identities can hold phone numbers. Keep this spreadsheet private.'],
    [''],
    ['Backups'],
    ['Use File > Version history, and keep a weekly copy of the spreadsheet.']
  ];

  sheet.getRange(1, 1, rows.length, 1).setValues(rows);
  sheet.getRange(1, 1).setFontSize(16).setFontWeight('bold').setFontColor('#0F766E');
  sheet.setColumnWidth(1, 950);
  sheet.getRange(1, 1, rows.length, 1).setWrap(true).setVerticalAlignment('top');
}

function seedMemberIdentities_() {
  var members = readMembers_();
  if (!members.length) return;

  var identities = readIdentities_();
  var seen = {};
  identities.forEach(function (it) {
    seen[it.memberId + '|' + it.name + '|' + it.mask] = true;
  });

  var rows = [];
  members.forEach(function (m) {
    var aliases = nameAliases_(m.name);
    var phone = normalizeMask_(m.fullPhone);
    aliases.forEach(function (alias) {
      var key = m.id + '|' + alias + '|';
      if (!seen[key]) {
        rows.push([newId_('I'), m.id, alias, '', '', 'Seed', 'Name only']);
        seen[key] = true;
      }
      if (phone) {
        var phoneKey = m.id + '|' + alias + '|' + phone;
        if (!seen[phoneKey]) {
          rows.push([newId_('I'), m.id, alias, phone, phone.indexOf('*') < 0 ? phone : '', 'Seed', 'Full phone']);
          seen[phoneKey] = true;
        }
      }
    });
  });

  if (rows.length) {
    var sheet = getSheet_(TABS.identities);
    var start = sheet.getLastRow() + 1;
    sheet.getRange(start, 1, rows.length, IDENTITY_HEADERS.length).setValues(rows);
  }
}

function ensureReviewView_() {
  var sheet = getSheet_(TABS.review);
  var maxRows = Math.max(sheet.getMaxRows() - 1, 1);
  sheet.getRange(2, 1, maxRows, 26).clearContent();
  sheet.getRange('A2').setFormula(
    '=IFERROR(FILTER(Payments!A2:L,Payments!A2:A<>"",Payments!K2:K<>"Allocated"),"No unmatched payments")'
  );
  sheet.setFrozenRows(1);
  sheet.setColumnWidth(1, 120);
  sheet.setColumnWidth(2, 130);
  sheet.setColumnWidth(3, 70);
  sheet.setColumnWidth(4, 180);
  sheet.setColumnWidth(5, 130);
  sheet.setColumnWidth(6, 75);
  sheet.setColumnWidth(7, 120);
  sheet.setColumnWidth(8, 80);
  sheet.setColumnWidth(9, 420);
  sheet.setColumnWidth(10, 80);
  sheet.setColumnWidth(11, 100);
  sheet.setColumnWidth(12, 320);
  sheet.getRange(1, 1, 1, REVIEW_HEADERS.length)
    .setValues([REVIEW_HEADERS])
    .setFontWeight('bold')
    .setFontColor('#FFFFFF')
    .setBackground('#134E4A');
}

/* ------------------------------------------------------------------ */
/* Imports                                                            */
/* ------------------------------------------------------------------ */

function importOctober() {
  ensureSetup_();

  var sheet = findSheet_(['October', 'OCTOBER', 'Oct', 'OCT', 'October 2026']);
  if (!sheet) {
    alert_('October import', 'No October tab found. Rename the tab to "October" or import manually.');
    return;
  }

  var rows = readOctoberTotals_(sheet);
  if (!rows.length) {
    alert_('October import', 'No member contributions were found on the October tab.');
    return;
  }

  var config = getConfig_();
  if (config.startMonth !== OCTOBER_IMPORT_MONTH) {
    alert_('October import',
      'Config > Ledger start month is ' + config.startMonth + '. Set it to ' +
        OCTOBER_IMPORT_MONTH + ' before importing October totals.');
    return;
  }

  var ledgerMonth = OCTOBER_IMPORT_MONTH;
  var firstSunday = firstSundayOfMonthKey_(ledgerMonth);

  var aggregate = {};
  var skipped = [];
  rows.forEach(function (row) {
    var idLike = /^M\d+$/i.test(row.name);
    var member = null;
    if (idLike) {
      member = findMemberById_(row.name);
      if (!member) {
        skipped.push(row.name + ' (unknown member ID)');
        return;
      }
    } else {
      member = findMemberByName_(row.name);
    }
    if (!member) {
      skipped.push(row.name);
      return;
    }
    var key = member.id;
    if (!aggregate[key]) {
      aggregate[key] = { member: member, name: row.name, amount: 0 };
    }
    aggregate[key].amount = round2_(aggregate[key].amount + row.amount);
  });

  var receiptsIndex = buildReceiptIndex_();
  var imported = 0;
  var importedTotal = 0;

  Object.keys(aggregate).forEach(function (key) {
    var item = aggregate[key];
    var receipt = 'IMPORT-' + ledgerMonth + '-' + item.member.id;
    if (receiptsIndex[receipt]) return;

    var result = ingestPayment_({
      receipt: receipt,
      paidAt: firstSunday,
      amount: item.amount,
      sender: item.name,
      phone: '',
      provider: 'October import',
      rawSms: 'Imported October total for ' + item.name + ': KES ' + item.amount.toFixed(2)
    }, receiptsIndex, {
      memberId: item.member.id,
      confidence: 'October import'
    });

    if (!result.duplicate) {
      imported++;
      importedTotal = round2_(importedTotal + item.amount);
    }
  });

  rebuildAllMonthTabs_();
  rebuildSummary_();
  SpreadsheetApp.flush();

  var message = 'Imported ' + imported + ' members, KES ' + importedTotal.toFixed(2) + '.';
  if (skipped.length) {
    message += '\n\nSkipped ambiguous names (resolve manually):\n' + skipped.join(', ');
  }
  alert_('October import', message);
}

function importIncomeTab() {
  ensureSetup_();

  var sheet = findSheet_(['Income', 'INCOME', 'M-Pesa Income', 'Mpesa Income']);
  if (!sheet) {
    alert_('Old Income import', 'No old Income tab found.');
    return;
  }

  var config = getConfig_();
  var defaultStart = dateKey_(firstDayOfMonthKey_(addMonthsKey_(config.startMonth, 1)));

  var response;
  try {
    var ui = SpreadsheetApp.getUi();
    response = ui.prompt(
      'Import old Income tab',
      'Import rows on or after which date? (YYYY-MM-DD)\n\nDefault: ' + defaultStart +
        '\n\nRows whose receipt is already in Payments are skipped.',
      ui.ButtonSet.OK_CANCEL
    );
    if (response.getSelectedButton() !== ui.Button.OK) return;
  } catch (err) {
    alert_('Old Income import', 'Open the sheet and run this from the Contribution ledger menu.');
    return;
  }

  var startText = String(response.getResponseText() || '').trim() || defaultStart;
  var startDate = parseDateKey_(startText);
  if (!startDate) {
    alert_('Old Income import', 'Enter a date as YYYY-MM-DD.');
    return;
  }
  var startDay = dateOnlyUtc_(startDate);

  var payments = readIncomeRows_(sheet);
  var receiptsIndex = buildReceiptIndex_();
  var imported = 0;
  var importedTotal = 0;
  var unmatched = 0;
  var skipped = 0;

  payments.forEach(function (p) {
    if (dateOnlyUtc_(p.paidAt).getTime() < startDay.getTime()) return;
    if (!p.receipt || receiptsIndex[p.receipt]) {
      skipped++;
      return;
    }
    var result = ingestPayment_(p, receiptsIndex, {});
    if (result.duplicate) {
      skipped++;
      return;
    }
    imported++;
    importedTotal = round2_(importedTotal + p.amount);
    if (!result.memberId) unmatched++;
  });

  rebuildAllMonthTabs_();
  rebuildSummary_();
  SpreadsheetApp.flush();

  alert_('Old Income import',
    'Imported ' + imported + ' payments, KES ' + importedTotal.toFixed(2) +
      '.\nUnmatched: ' + unmatched + '\nSkipped: ' + skipped);
}

function readOctoberTotals_(sheet) {
  var lastRow = sheet.getLastRow();
  var lastCol = sheet.getLastColumn();
  if (lastRow < 1 || lastCol < 1) return [];

  var values = sheet.getRange(1, 1, lastRow, lastCol).getValues();

  var headerRow = -1;
  var bestScore = 0;
  var maxScan = Math.min(values.length, 15);
  for (var r = 0; r < maxScan; r++) {
    var score = 0;
    for (var c = 0; c < values[r].length; c++) {
      var text = String(values[r][c] || '').toLowerCase();
      if (/name|member|contributor/.test(text)) score += 3;
      if (/total|amount|paid|contribution/.test(text)) score += 2;
      if (/week|date|sunday/.test(text)) score += 1;
    }
    if (score > bestScore) {
      bestScore = score;
      headerRow = r;
    }
  }
  if (bestScore < 2) headerRow = -1;

  var header = headerRow >= 0 ? values[headerRow] : [];
  var nameCol = -1;
  var totalCol = -1;
  var ignore = {};
  var bestNameScore = 0;

  for (var c2 = 0; c2 < header.length; c2++) {
    var h = String(header[c2] || '').toLowerCase();
    var nameScore = 0;
    if (/member\s*id|^id$/.test(h)) {
      nameScore = 0;
    } else if (/\bname\b|contributor/.test(h)) {
      nameScore = 3;
    } else if (/member/.test(h)) {
      nameScore = 1;
    }
    if (nameScore > bestNameScore) {
      bestNameScore = nameScore;
      nameCol = c2;
    }

    if (totalCol < 0 && /total|amount|paid|contribution/.test(h) &&
        !/week|date|expected|target|balance/.test(h)) {
      totalCol = c2;
    }
    if (/expected|target|balance|status|notes?|phone|receipt|date|^no\.?$/.test(h)) ignore[c2] = true;
  }

  var dataStart = headerRow >= 0 ? headerRow + 1 : 0;

  if (nameCol < 0) {
    var bestText = -1;
    for (var c3 = 0; c3 < lastCol; c3++) {
      var textCount = 0;
      for (var r2 = dataStart; r2 < Math.min(values.length, dataStart + 50); r2++) {
        var cell = values[r2][c3];
        if (typeof cell === 'string' && cell.trim() && !/^\d+(\.\d+)?$/.test(cell.trim())) {
          textCount++;
        }
      }
      if (textCount > bestText) {
        bestText = textCount;
        nameCol = c3;
      }
    }
  }
  if (nameCol < 0) nameCol = 0;

  var out = [];
  for (var r3 = dataStart; r3 < values.length; r3++) {
    var row = values[r3];
    if (!row || row.join('').trim() === '') continue;

    var name = String(row[nameCol] || '').replace(/\s+/g, ' ').trim();
    if (!name) continue;

    var low = name.toLowerCase();
    if (/^(total|totals|expected|target|balance|grand total|subtotal|week|sunday|name|member|contributor)\b/.test(low)) {
      continue;
    }
    if (/^\d+(\.\d+)?$/.test(name)) continue;

    var amount = 0;
    if (totalCol >= 0) {
      amount = toNumber_(row[totalCol]);
    } else {
      for (var c4 = nameCol + 1; c4 < row.length; c4++) {
        if (ignore[c4]) continue;
        amount += toNumber_(row[c4]);
      }
    }
    amount = round2_(amount);
    if (amount <= 0) continue;

    out.push({ name: name, amount: amount });
  }
  return out;
}

function readIncomeRows_(sheet) {
  var lastRow = sheet.getLastRow();
  var lastCol = sheet.getLastColumn();
  if (lastRow < 2 || lastCol < 1) return [];

  var values = sheet.getRange(1, 1, lastRow, lastCol).getValues();
  var header = values[0].map(function (v) { return String(v || '').toLowerCase(); });

  function findHeader(pattern) {
    for (var i = 0; i < header.length; i++) {
      if (pattern.test(header[i])) return i;
    }
    return -1;
  }

  var cols = {
    logged: findHeader(/logged|date/),
    sender: findHeader(/sender|name/),
    amount: findHeader(/amount/),
    provider: findHeader(/provider/),
    phone: findHeader(/phone|number/),
    receipt: findHeader(/receipt|code|ref/),
    time: findHeader(/transaction time|paid at|time/)
  };

  if (cols.receipt < 0 || cols.sender < 0 || cols.amount < 0) {
    cols.logged = 0;
    cols.sender = 1;
    cols.amount = 2;
    cols.provider = 3;
    cols.phone = 4;
    cols.receipt = 5;
    cols.time = 6;
  }

  var out = [];
  for (var r = 1; r < values.length; r++) {
    var row = values[r];
    var amount = round2_(toNumber_(row[cols.amount]));
    if (amount <= 0) continue;

    var sender = String(row[cols.sender] || '').trim() || 'Unknown sender';
    var phone = cols.phone >= 0 ? String(row[cols.phone] || '').trim() : '';
    var provider = cols.provider >= 0 ? String(row[cols.provider] || '').trim() : '';
    var timeValue = cols.time >= 0 ? row[cols.time] : row[cols.logged];
    if (!timeValue && cols.logged >= 0) timeValue = row[cols.logged];
    var paidAt = parseTimestamp_(timeValue);

    var receipt = String(row[cols.receipt] || '').trim();
    if (!receipt) {
      receipt = 'LEGACY-' + (r + 1) + '-' +
        Utilities.formatDate(paidAt, TIMEZONE, 'yyyyMMddHHmmss');
    }

    out.push({
      receipt: receipt,
      paidAt: paidAt,
      amount: amount,
      sender: sender,
      phone: phone,
      provider: provider || 'M-PESA',
      rawSms: 'Imported from old Income tab. Receipt ' + receipt +
        ', provider ' + (provider || 'M-PESA') + '.'
    });
  }
  return out;
}

/* ------------------------------------------------------------------ */
/* Ingestion and allocation                                           */
/* ------------------------------------------------------------------ */

function ingestPayment_(payload, receiptsIndex, options) {
  options = options || {};
  var receipt = payload.receipt;

  if (receiptsIndex && receiptsIndex[receipt]) {
    return {
      duplicate: true, memberId: null, match: null, allocations: [],
      remaining: 0, status: 'Duplicate'
    };
  }

  var match;
  if (options.memberId) {
    match = { memberId: options.memberId, confidence: options.confidence || 'Imported', note: '' };
  } else {
    match = matchMember_(payload.sender, payload.phone);
  }

  var memberId = match.memberId || '';
  var status;
  var note = '';
  if (!memberId) {
    status = match.confidence === 'Ambiguous' ? 'Needs review' : 'Unmatched';
    note = match.note || '';
  } else {
    status = 'Allocated';
  }

  var sheet = getSheet_(TABS.payments);
  var row = sheet.getLastRow() + 1;
  var values = [
    safeText_(receipt),
    payload.paidAt,
    round2_(payload.amount),
    safeText_(String(payload.sender || 'Unknown sender')),
    safeText_(String(payload.phone || '')),
    safeText_(memberId),
    safeText_(match.confidence || ''),
    safeText_(String(payload.provider || '')),
    safeText_(String(payload.rawSms || '')),
    0,
    status,
    safeText_(note)
  ];
  sheet.getRange(row, 1, 1, PAYMENT_HEADERS.length).setValues([values]);
  sheet.getRange(row, 2).setNumberFormat('yyyy-mm-dd hh:mm');
  sheet.getRange(row, 3).setNumberFormat('#,##0.00');
  sheet.getRange(row, 10).setFormula(
    '=SUMIFS(Allocations!$G$2:$G,Allocations!$B$2:$B,$A' + row + ',Allocations!$I$2:$I,"<>Yes")'
  );

  if (receiptsIndex) receiptsIndex[receipt] = row;

  var allocationSummary = [];
  var remaining = 0;

  if (memberId) {
    var result = allocatePayment_(receipt, memberId, payload.amount, payload.paidAt);
    allocationSummary = result.rows.map(function (a) {
      return { month: a.month, week: a.week, slot: a.slotKey, amount: a.amount };
    });
    remaining = result.remaining;

    if (remaining > 0.009) {
      status = 'Needs review';
      note = 'Allocated up to the prepay cap or membership end. Remaining KES ' +
        remaining.toFixed(2) + ' needs a manual decision.';
      sheet.getRange(row, 11).setValue(status);
      sheet.getRange(row, 12).setValue(safeText_(note));
    }
  }

  return {
    duplicate: false,
    memberId: memberId || null,
    match: match.confidence || null,
    allocations: allocationSummary,
    remaining: remaining,
    status: status
  };
}

/**
 * Writes an outgoing transaction to the MoneyOut tab. Receipt is the upsert key:
 * a note edited on the phone updates the existing row instead of adding a new one.
 */
function ingestExpense_(payload) {
  var sheet = getSheet_(TABS.expenses);
  var lastRow = sheet.getLastRow();
  var receipt = String(payload.receipt || '').trim();
  var row = -1;

  if (lastRow >= 2) {
    var receipts = sheet.getRange(2, 1, lastRow - 1, 1).getValues();
    for (var i = 0; i < receipts.length; i++) {
      if (String(receipts[i][0] || '').trim() === receipt) {
        row = i + 2;
        break;
      }
    }
  }
  var isUpdate = row > 0;

  var values = [
    safeText_(receipt),
    payload.paidAt,
    round2_(payload.amount),
    safeText_(payload.type || 'EXPENSE'),
    safeText_(payload.recipient || ''),
    safeText_(payload.category || 'Uncategorized'),
    safeText_(payload.note || ''),
    safeText_(payload.provider || ''),
    round2_(payload.balance),
    round2_(payload.fee),
    toNumber_(payload.simSlot),
    safeText_(payload.rawSms || ''),
    new Date(),
    'Logged'
  ];

  if (isUpdate) {
    sheet.getRange(row, 1, 1, EXPENSE_HEADERS.length).setValues([values]);
  } else {
    sheet.appendRow(values);
    row = sheet.getLastRow();
  }

  sheet.getRange(row, 2).setNumberFormat('yyyy-mm-dd hh:mm');
  sheet.getRange(row, 3).setNumberFormat('#,##0.00');
  sheet.getRange(row, 9).setNumberFormat('#,##0.00');
  sheet.getRange(row, 10).setNumberFormat('#,##0.00');
  sheet.getRange(row, 13).setNumberFormat('yyyy-mm-dd hh:mm');

  return {
    duplicate: false,
    updated: isUpdate,
    status: isUpdate ? 'Updated' : 'Logged'
  };
}

function allocatePayment_(receipt, memberId, amount, paidAt) {
  var config = getConfig_();
  var weekly = round2_(toNumber_(config.weekly) || WEEKLY_DEFAULT);
  var allocations = readAllocations_();

  var usedBySlot = {};
  var already = 0;

  allocations.forEach(function (a) {
    if (a.reversed === 'Yes') return;
    if (a.memberId === memberId) {
      var key = memberId + '|' + dateKey_(a.slotDate);
      usedBySlot[key] = round2_((usedBySlot[key] || 0) + a.amount);
    }
    if (a.receipt === receipt) {
      already = round2_(already + a.amount);
    }
  });

  var remaining = round2_(round2_(amount) - already);
  if (remaining <= 0.009) return { rows: [], remaining: 0, months: [] };

  var start = parseDateKey_(config.startSunday) ||
    firstSundayOfMonthKey_(config.startMonth);

  var member = null;
  readMembers_().forEach(function (m) {
    if (m.id === memberId) member = m;
  });

  if (member && member.joined) {
    var joined = dateOnlyUtc_(member.joined);
    if (joined.getTime() > start.getTime()) start = joined;
  }
  var startDow = start.getUTCDay();
  if (startDow !== 0) start = addDays_(start, 7 - startDow);

  var current = currentMonthKey_();
  var prepayMax = Math.max(1, toNumber_(config.prepayMax) || PREPAY_MAX_MONTHS_DEFAULT);
  var horizonEnd = lastSundayOfMonthKey_(addMonthsKey_(current, prepayMax - 1));
  if (horizonEnd.getTime() < start.getTime()) {
    horizonEnd = lastSundayOfMonthKey_(config.startMonth);
  }

  if (member && member.left) {
    var leftMonth = monthKey_(member.left);
    if (leftMonth && MONTH_KEY_RE.test(leftMonth)) {
      var leftEnd = lastSundayOfMonthKey_(leftMonth);
      if (leftEnd && leftEnd.getTime() < horizonEnd.getTime()) horizonEnd = leftEnd;
    }
  }

  var slot = new Date(start.getTime());
  var rows = [];
  var touched = {};

  while (slot.getTime() <= horizonEnd.getTime() && remaining > 0.009) {
    var slotKey = memberId + '|' + dateKey_(slot);
    var used = usedBySlot[slotKey] || 0;
    var capacity = round2_(weekly - used);

    if (capacity > 0.009) {
      var take = round2_(Math.min(remaining, capacity));
      var month = monthKey_(slot);
      var week = weekNumberInMonth_(slot);
      var daysLate = Math.max(0,
        Math.round((dateOnlyUtc_(paidAt).getTime() - slot.getTime()) / 86400000));

      rows.push({
        id: newId_('A'),
        receipt: receipt,
        memberId: memberId,
        slotDate: slot,
        slotKey: dateKey_(slot),
        month: month,
        week: week,
        amount: take,
        daysLate: daysLate,
        reversed: 'No'
      });

      usedBySlot[slotKey] = round2_(used + take);
      remaining = round2_(remaining - take);
      touched[month] = true;
    }

    slot = addDays_(slot, 7);
  }

  if (rows.length) {
    var sheet = getSheet_(TABS.allocations);
    var startRow = sheet.getLastRow() + 1;
    var values = rows.map(function (a) {
      return [a.id, safeText_(a.receipt), safeText_(a.memberId),
        a.slotDate, a.month, a.week, a.amount, a.daysLate, a.reversed];
    });
    sheet.getRange(startRow, 1, values.length, ALLOCATION_HEADERS.length).setValues(values);
    sheet.getRange(startRow, 4, values.length, 1).setNumberFormat('yyyy-mm-dd');
    sheet.getRange(startRow, 7, values.length, 1).setNumberFormat('#,##0.00');
  }

  Object.keys(touched).forEach(function (m) { ensureMonthTab_(m); });

  return { rows: rows, remaining: remaining, months: Object.keys(touched) };
}

function repairPayment_(paymentRow, payload, receiptsIndex) {
  var sheet = getSheet_(TABS.payments);
  var values = sheet.getRange(paymentRow, 1, 1, PAYMENT_HEADERS.length).getValues()[0];

  var receipt = String(values[0] || payload.receipt);
  var amount = round2_(toNumber_(values[2]) || payload.amount);
  var sender = String(values[3] || payload.sender || '');
  var phone = String(values[4] || payload.phone || '');
  var memberId = String(values[5] || '').trim();
  var confidence = String(values[6] || '').trim();
  var paidAt = values[1] instanceof Date ? values[1] : parseTimestamp_(values[1] || payload.paidAt);
  var existingStatus = String(values[10] || '').trim();

  // Repair a partial write: restore the display formula and formats too.
  sheet.getRange(paymentRow, 2).setNumberFormat('yyyy-mm-dd hh:mm');
  sheet.getRange(paymentRow, 3).setNumberFormat('#,##0.00');
  sheet.getRange(paymentRow, 10).setFormula(
    '=SUMIFS(Allocations!$G$2:$G,Allocations!$B$2:$B,$A' + paymentRow + ',Allocations!$I$2:$I,"<>Yes")'
  );

  if (!memberId) {
    var match = matchMember_(sender, phone);
    if (match.memberId) {
      memberId = match.memberId;
      confidence = match.confidence || 'Repaired';
      sheet.getRange(paymentRow, 6).setValue(safeText_(memberId));
      sheet.getRange(paymentRow, 7).setValue(safeText_(confidence));
    }
  }

  var result = {
    duplicate: true, memberId: memberId || null, match: confidence || null,
    allocations: [], remaining: 0, status: existingStatus || 'Duplicate'
  };

  if (!memberId) return result;

  var allocation = allocatePayment_(receipt, memberId, amount, paidAt);
  result.allocations = allocation.rows.map(function (a) {
    return { month: a.month, week: a.week, slot: a.slotKey, amount: a.amount };
  });
  result.remaining = allocation.remaining;

  if (allocation.remaining > 0.009) {
    result.status = 'Needs review';
    sheet.getRange(paymentRow, 11).setValue('Needs review');
    sheet.getRange(paymentRow, 12).setValue(
      safeText_('Allocated up to the prepay cap or membership end. Remaining KES ' +
        allocation.remaining.toFixed(2) + ' needs a manual decision.')
    );
  } else if (allocation.rows.length || existingStatus !== 'Allocated') {
    result.status = 'Allocated';
    sheet.getRange(paymentRow, 11).setValue('Allocated');
    sheet.getRange(paymentRow, 12).setValue('Completed on retry');
  }

  return result;
}

/* ------------------------------------------------------------------ */
/* Matching                                                           */
/* ------------------------------------------------------------------ */

function matchMember_(rawName, rawPhone) {
  var senderAliases = nameAliases_(rawName);
  var mask = normalizeMask_(rawPhone);
  if (!senderAliases.length) {
    return { memberId: null, confidence: 'Unmatched', note: 'Sender name was empty' };
  }

  var members = readMembers_();
  var identities = readIdentities_();

  var byName = {};
  function addName(name, memberId) {
    if (!name || !memberId) return;
    byName[name] = byName[name] || {};
    byName[name][memberId] = true;
  }

  members.forEach(function (m) {
    nameAliases_(m.name).forEach(function (a) { addName(a, m.id); });
  });

  var memberIds = {};
  members.forEach(function (m) { memberIds[m.id] = true; });

  var identityEntries = identities.filter(function (it) {
    return !!memberIds[it.memberId];
  }).map(function (it) {
    var aliases = nameAliases_(it.name);
    aliases.forEach(function (a) { addName(a, it.memberId); });
    return { memberId: it.memberId, aliases: aliases, mask: it.mask };
  });

  // The Members sheet is authoritative for a phone the user has entered.
  members.forEach(function (m) {
    var memberMask = normalizeMask_(m.fullPhone);
    if (!memberMask) return;
    identityEntries.push({
      memberId: m.id,
      aliases: nameAliases_(m.name),
      mask: memberMask
    });
  });

  // 1. Name + masked number.
  if (mask) {
    var exact = [];
    identityEntries.forEach(function (e) {
      if (!e.mask) return;
      if (!maskMatches_(e.mask, mask)) return;
      if (!intersects_(e.aliases, senderAliases)) return;
      if (exact.indexOf(e.memberId) < 0) exact.push(e.memberId);
    });
    if (exact.length === 1) {
      return { memberId: exact[0], confidence: 'Name + number', note: '' };
    }
    if (exact.length > 1) {
      return {
        memberId: null, confidence: 'Ambiguous',
        note: 'Multiple members share this name and number'
      };
    }
  }

  // 2. Unique name only.
  var nameMatches = [];
  senderAliases.forEach(function (a) {
    if (!byName[a]) return;
    Object.keys(byName[a]).forEach(function (id) {
      if (nameMatches.indexOf(id) < 0) nameMatches.push(id);
    });
  });

  if (nameMatches.length === 1) {
    if (mask) {
      rememberIdentity_(nameMatches[0], rawName, rawPhone, 'Auto', 'Name only');
    }
    return { memberId: nameMatches[0], confidence: 'Name only', note: '' };
  }
  if (nameMatches.length > 1) {
    return {
      memberId: null, confidence: 'Ambiguous',
      note: 'Multiple members share this name'
    };
  }

  return { memberId: null, confidence: 'Unmatched', note: '' };
}

function rememberIdentity_(memberId, rawName, rawPhone, source, confidence) {
  if (!memberId) return;

  var name = normalizeNameKeepParens_(rawName);
  var mask = normalizeMask_(rawPhone);
  if (!name) return;

  var aliases = nameAliases_(name);
  var identities = readIdentities_();

  for (var i = 0; i < identities.length; i++) {
    var it = identities[i];
    if (it.memberId !== memberId) continue;
    if (!intersects_(aliases, nameAliases_(it.name))) continue;

    if (!mask && !it.mask) return;
    if (mask && it.mask && maskMatches_(mask, it.mask)) return;

    if (mask && !it.mask) {
      var sheet = getSheet_(TABS.identities);
      sheet.getRange(it.row, 4).setValue(mask);
      sheet.getRange(it.row, 5).setValue(mask.indexOf('*') < 0 ? mask : '');
      return;
    }
  }

  getSheet_(TABS.identities).appendRow([
    newId_('I'), memberId, name, mask,
    mask.indexOf('*') < 0 ? mask : '',
    source || 'Auto', confidence || 'Name only'
  ]);
}

function resolveUnmatched() {
  ensureSetup_();

  var ui;
  var ss = getSpreadsheet_();
  try {
    ui = SpreadsheetApp.getUi();
  } catch (err) {
    return;
  }

  var range = ss.getActiveRange();
  if (!range) {
    ui.alert('Select a row on the Unmatched tab first.');
    return;
  }

  var sheet = range.getSheet();
  if (sheet.getName() !== TABS.review && sheet.getName() !== TABS.payments) {
    ui.alert('Select a row on the Unmatched or Payments tab first.');
    return;
  }
  var row = range.getRow();
  if (row < 2) {
    ui.alert('Select a data row, not the header.');
    return;
  }

  var receipt = String(sheet.getRange(row, 1).getValue() || '').trim();
  if (!receipt) {
    ui.alert('That row has no receipt. Select a row on the Unmatched tab.');
    return;
  }

  var payments = getSheet_(TABS.payments);
  var receiptsIndex = buildReceiptIndex_();
  var paymentRow = receiptsIndex[receipt];
  if (!paymentRow) {
    ui.alert('Receipt ' + receipt + ' was not found in Payments.');
    return;
  }

  var values = payments.getRange(paymentRow, 1, 1, PAYMENT_HEADERS.length).getValues()[0];
  var sender = String(values[3] || '');
  var phone = String(values[4] || '');
  var amount = round2_(toNumber_(values[2]));
  var existingMember = String(values[5] || '').trim();
  var paidAt = values[1] instanceof Date ? values[1] : parseTimestamp_(values[1]);

  var response = ui.prompt(
    'Resolve ' + receipt,
    'Sender: ' + sender +
      '\nAmount: KES ' + amount.toFixed(2) +
      '\n\nEnter the Member ID (see the Members tab) or the exact display name:',
    ui.ButtonSet.OK_CANCEL
  );
  if (response.getSelectedButton() !== ui.Button.OK) return;

  var input = String(response.getResponseText() || '').trim();
  if (!input) return;

  var members = readMembers_();
  var target = null;

  members.forEach(function (m) {
    if (m.id.toUpperCase() === input.toUpperCase()) target = m;
  });

  if (!target) {
    var matches = members.filter(function (m) {
      return aliasesIntersect_(m.name, input);
    });
    if (matches.length === 1) target = matches[0];
  }

  if (!target) {
    ui.alert('Member not found. Use the Member ID from the Members tab.');
    return;
  }

  if (existingMember && existingMember !== target.id) {
    ui.alert(
      'Already matched',
      receipt + ' is currently matched to ' + existingMember +
        '. Reverse its allocations before assigning a different member.',
      ui.ButtonSet.OK
    );
    return;
  }

  payments.getRange(paymentRow, 6).setValue(safeText_(target.id));
  payments.getRange(paymentRow, 7).setValue('Manual');
  rememberIdentity_(target.id, sender, phone, 'Manual', 'Manual');

  var allocation = allocatePayment_(receipt, target.id, amount, paidAt);

  if (allocation.remaining > 0.009) {
    payments.getRange(paymentRow, 11).setValue('Needs review');
    payments.getRange(paymentRow, 12).setValue(
      safeText_('Allocated up to the prepay cap or membership end. Remaining KES ' +
        allocation.remaining.toFixed(2) + ' needs a manual decision.')
    );
  } else {
    payments.getRange(paymentRow, 11).setValue('Allocated');
    payments.getRange(paymentRow, 12).setValue('Resolved manually to ' + target.id);
  }

  rebuildSummary_();
  SpreadsheetApp.flush();
  ui.alert('Resolved', receipt + ' -> ' + target.id + ' ' + target.name + '.', ui.ButtonSet.OK);
}

/* ------------------------------------------------------------------ */
/* Month tabs                                                         */
/* ------------------------------------------------------------------ */

function ensureMonthTab_(monthKey) {
  var ss = getSpreadsheet_();
  var sheet = ss.getSheetByName(monthKey);
  if (sheet && sheet.getLastRow() > 0) return sheet;
  return buildMonthSheet_(monthKey, true);
}

function rebuildAllMonthTabs_() {
  var ss = getSpreadsheet_();
  var keys = ss.getSheets()
    .map(function (s) { return s.getName(); })
    .filter(function (n) { return MONTH_KEY_RE.test(n); });

  readAllocations_().forEach(function (a) {
    if (a.month && MONTH_KEY_RE.test(a.month)) keys.push(a.month);
  });
  keys = unique_(keys);

  keys.forEach(function (k) { buildMonthSheet_(k, true); });
  ensureMonthTab_(currentMonthKey_());
}

function buildMonthSheet_(monthKey, rebuild) {
  var ss = getSpreadsheet_();
  var year = parseInt(monthKey.substring(0, 4), 10);
  var month = parseInt(monthKey.substring(5, 7), 10);
  var sundays = sundaysInMonth_(year, month);
  if (!sundays.length) return null;

  var sheet = ss.getSheetByName(monthKey);
  if (sheet && !rebuild) return sheet;

  if (!sheet) {
    sheet = ss.insertSheet(monthKey);
  } else {
    sheet.clear();
    sheet.clearConditionalFormatRules();
  }

  sheet.setHiddenGridlines(true);

  var members = readMembers_();
  var config = getConfig_();
  var weekly = round2_(toNumber_(config.weekly) || WEEKLY_DEFAULT);
  var nWeeks = sundays.length;

  var firstWeekCol = 3;
  var lastWeekCol = firstWeekCol + nWeeks - 1;
  var totalCol = lastWeekCol + 1;
  var statusCol = totalCol + 1;
  var aheadCol = totalCol + 2;
  var lastCol = aheadCol;
  var blockLastCol = Math.max(lastCol, 12);

  var totalLetter = columnLetter_(totalCol);
  var lastWeekLetter = columnLetter_(lastWeekCol);
  var lastMemberRow = 4 + members.length;

  if (sheet.getMaxColumns() < blockLastCol) {
    sheet.insertColumnsAfter(sheet.getMaxColumns(), blockLastCol - sheet.getMaxColumns());
  }

  // Title
  sheet.getRange(1, 1, 1, Math.max(sheet.getMaxColumns(), blockLastCol)).breakApart();
  sheet.getRange(1, 1, 1, blockLastCol).merge()
    .setValue(monthLabel_(monthKey) + ' - Contribution Sheet');
  sheet.getRange(1, 1)
    .setFontWeight('bold')
    .setFontSize(14)
    .setFontColor('#FFFFFF')
    .setBackground('#0F766E');
  sheet.setRowHeight(1, 30);

  // Monthly metrics
  var labels = ['Sundays', 'Target / member', 'Expected', 'Collected', 'Shortfall', 'Unmatched'];
  var labelCols = [1, 3, 5, 7, 9, 11];
  labelCols.forEach(function (c, i) {
    sheet.getRange(2, c).setValue(labels[i])
      .setFontWeight('bold')
      .setFontColor('#475569');
  });

  sheet.getRange(2, 2).setValue(nWeeks).setNumberFormat('0');
  sheet.getRange(2, 4).setFormula('=B2*VLOOKUP("Weekly amount (KES)",Config!$A:$B,2,FALSE)').setNumberFormat('#,##0.00');
  sheet.getRange(2, 6).setFormula('=COUNTIF(Members!$C$2:$C,"Active")*D2').setNumberFormat('#,##0.00');

  if (members.length) {
    sheet.getRange(2, 8).setFormula(
      '=SUM(' + totalLetter + '5:' + totalLetter + lastMemberRow + ')'
    ).setNumberFormat('#,##0.00');
  } else {
    sheet.getRange(2, 8).setValue(0).setNumberFormat('#,##0.00');
  }

  sheet.getRange(2, 10).setFormula('=F2-H2').setNumberFormat('#,##0.00');

  var nextKey = addMonthsKey_(monthKey, 1);
  var nextYear = parseInt(nextKey.substring(0, 4), 10);
  var nextMonth = parseInt(nextKey.substring(5, 7), 10);
  sheet.getRange(2, 12).setFormula(
    '=COUNTIFS(Payments!$B$2:$B,">="&DATE(' + year + ',' + month + ',1),' +
    'Payments!$B$2:$B,"<"&DATE(' + nextYear + ',' + nextMonth + ',1),' +
    'Payments!$K$2:$K,"<>Allocated")'
  ).setNumberFormat('0');

  // Header row
  sheet.getRange(4, 1, 1, 2).setValues([['Member ID', 'Name']]);
  sheet.getRange(4, firstWeekCol, 1, nWeeks).setValues([sundays]);
  sheet.getRange(4, firstWeekCol, 1, nWeeks).setNumberFormat('ddd d mmm');
  sheet.getRange(4, totalCol).setValue('Total');
  sheet.getRange(4, statusCol).setValue('Status');
  sheet.getRange(4, aheadCol).setValue('Paid ahead');
  sheet.getRange(4, 1, 1, lastCol)
    .setFontWeight('bold')
    .setFontColor('#FFFFFF')
    .setBackground('#134E4A')
    .setHorizontalAlignment('center')
    .setVerticalAlignment('middle');
  sheet.setRowHeight(4, 40);

  // Member rows
  if (members.length) {
    sheet.getRange(5, 1, members.length, 2)
      .setValues(members.map(function (m) { return [safeText_(m.id), safeText_(m.name)]; }));

    var weekFormulas = [];
    var totalFormulas = [];
    var statusFormulas = [];
    var aheadFormulas = [];

    for (var i = 0; i < members.length; i++) {
      var r = 5 + i;
      var rowFormulas = [];

      for (var w = 0; w < nWeeks; w++) {
        var colLetter = columnLetter_(firstWeekCol + w);
        rowFormulas.push(
          '=SUMIFS(Allocations!$G$2:$G,Allocations!$C$2:$C,$A' + r +
          ',Allocations!$D$2:$D,' + colLetter + '$4,Allocations!$I$2:$I,"<>Yes")'
        );
      }

      weekFormulas.push(rowFormulas);
      totalFormulas.push(['=SUM(C' + r + ':' + lastWeekLetter + r + ')']);
      statusFormulas.push([
        '=IF(' + totalLetter + r + '=0,"Behind",IF(' + totalLetter + r +
        '>=$D$2,"Paid","Partial"))'
      ]);
      aheadFormulas.push([
        '=SUMIFS(Allocations!$G$2:$G,Allocations!$C$2:$C,$A' + r +
        ',Allocations!$D$2:$D,">"&' + lastWeekLetter + '$4,Allocations!$I$2:$I,"<>Yes")'
      ]);
    }

    sheet.getRange(5, firstWeekCol, members.length, nWeeks).setFormulas(weekFormulas);
    sheet.getRange(5, totalCol, members.length, 1).setFormulas(totalFormulas);
    sheet.getRange(5, statusCol, members.length, 1).setFormulas(statusFormulas);
    sheet.getRange(5, aheadCol, members.length, 1).setFormulas(aheadFormulas);

    sheet.getRange(5, firstWeekCol, members.length, nWeeks).setNumberFormat('#,##0.00');
    sheet.getRange(5, totalCol, members.length, 1).setNumberFormat('#,##0.00');
    sheet.getRange(5, aheadCol, members.length, 1).setNumberFormat('#,##0.00');
  }

  // Totals and expected footer
  var footerRow = lastMemberRow + 1;
  sheet.getRange(footerRow, 1).setValue('TOTAL').setFontWeight('bold');

  if (members.length) {
    for (var w2 = 0; w2 < nWeeks; w2++) {
      var cl = columnLetter_(firstWeekCol + w2);
      sheet.getRange(footerRow, firstWeekCol + w2)
        .setFormula('=SUM(' + cl + '5:' + cl + lastMemberRow + ')');
    }
    sheet.getRange(footerRow, totalCol)
      .setFormula('=SUM(' + totalLetter + '5:' + totalLetter + lastMemberRow + ')');
  }

  sheet.getRange(footerRow, firstWeekCol, 1, nWeeks).setNumberFormat('#,##0.00');
  sheet.getRange(footerRow, totalCol).setNumberFormat('#,##0.00');

  var expectedRow = footerRow + 1;
  sheet.getRange(expectedRow, 1).setValue('EXPECTED').setFontWeight('bold');
  for (var w3 = 0; w3 < nWeeks; w3++) {
    sheet.getRange(expectedRow, firstWeekCol + w3)
      .setFormula('=COUNTIF(Members!$C$2:$C,"Active")*VLOOKUP("Weekly amount (KES)",Config!$A:$B,2,FALSE)');
  }
  sheet.getRange(expectedRow, totalCol)
    .setFormula('=SUM(C' + expectedRow + ':' + lastWeekLetter + expectedRow + ')');
  sheet.getRange(expectedRow, firstWeekCol, 1, nWeeks).setNumberFormat('#,##0.00');
  sheet.getRange(expectedRow, totalCol).setNumberFormat('#,##0.00');

  var noteRow = expectedRow + 2;
  sheet.getRange(noteRow, 1)
    .setValue('Week cells are SUMIFS over Allocations. Do not type here. ' +
      'The target changes with the number of Sundays in the month.')
    .setFontStyle('italic')
    .setFontColor('#64748B');

  // Borders
  if (members.length) {
    sheet.getRange(4, 1, members.length + 1, lastCol)
      .setBorder(true, true, true, true, true, true, '#E2E8F0', SpreadsheetApp.BorderStyle.SOLID);
  } else {
    sheet.getRange(4, 1, 2, lastCol)
      .setBorder(true, true, true, true, true, true, '#E2E8F0', SpreadsheetApp.BorderStyle.SOLID);
  }

  // Layout
  sheet.setColumnWidth(1, 70);
  sheet.setColumnWidth(2, 190);
  for (var w4 = 0; w4 < nWeeks; w4++) sheet.setColumnWidth(firstWeekCol + w4, 90);
  sheet.setColumnWidth(totalCol, 85);
  sheet.setColumnWidth(statusCol, 85);
  sheet.setColumnWidth(aheadCol, 95);
  sheet.setFrozenRows(4);

  // Conditional formatting
  var rules = [];
  if (members.length) {
    var weekRange = sheet.getRange(5, firstWeekCol, members.length, nWeeks);
    rules.push(SpreadsheetApp.newConditionalFormatRule()
      .whenNumberEqualTo(0).setBackground('#FEE2E2').setRanges([weekRange]).build());
    if (weekly > 1) {
      rules.push(SpreadsheetApp.newConditionalFormatRule()
        .whenNumberBetween(1, weekly - 0.01)
        .setBackground('#FEF3C7').setRanges([weekRange]).build());
    }
    rules.push(SpreadsheetApp.newConditionalFormatRule()
      .whenNumberEqualTo(weekly).setBackground('#D1FAE5').setRanges([weekRange]).build());

    var statusRange = sheet.getRange(5, statusCol, members.length, 1);
    rules.push(SpreadsheetApp.newConditionalFormatRule()
      .whenTextEqualTo('Paid').setBackground('#D1FAE5').setRanges([statusRange]).build());
    rules.push(SpreadsheetApp.newConditionalFormatRule()
      .whenTextEqualTo('Partial').setBackground('#FEF3C7').setRanges([statusRange]).build());
    rules.push(SpreadsheetApp.newConditionalFormatRule()
      .whenTextEqualTo('Behind').setBackground('#FEE2E2').setRanges([statusRange]).build());
  }
  sheet.setConditionalFormatRules(rules);

  return sheet;
}

/* ------------------------------------------------------------------ */
/* Summary                                                            */
/* ------------------------------------------------------------------ */

function rebuildSummary_() {
  var ss = getSpreadsheet_();
  var sheet = ss.getSheetByName(TABS.summary);
  if (!sheet) sheet = ss.insertSheet(TABS.summary);

  sheet.clear();
  sheet.clearConditionalFormatRules();
  sheet.setHiddenGridlines(true);

  var members = readMembers_();
  var config = getConfig_();
  var weekly = round2_(toNumber_(config.weekly) || WEEKLY_DEFAULT);
  var current = currentMonthKey_();

  var allocations = readAllocations_();
  var payments = sheetObjects_(getSheet_(TABS.payments));
  var expenses = sheetObjects_(getSheet_(TABS.expenses));

  var sentByMonth = {};
  var totalSent = 0;
  expenses.forEach(function (x) {
    var amount = round2_(toNumber_(x['Amount']));
    var paidAt = x['Paid at'];
    if (!(paidAt instanceof Date)) paidAt = parseTimestamp_(paidAt);
    var mk = monthKey_(paidAt);
    sentByMonth[mk] = round2_((sentByMonth[mk] || 0) + amount);
    totalSent = round2_(totalSent + amount);
  });
  var totalCollected = 0;
  Object.keys(allocByMonth).forEach(function (mk) {
    totalCollected = round2_(totalCollected + allocByMonth[mk]);
  });

  var allocByMemberMonth = {};
  var allocByMonth = {};

  allocations.forEach(function (a) {
    if (a.reversed === 'Yes') return;
    var mk = a.month || monthKey_(a.slotDate);
    allocByMonth[mk] = round2_((allocByMonth[mk] || 0) + a.amount);
    var key = a.memberId + '|' + mk;
    allocByMemberMonth[key] = round2_((allocByMemberMonth[key] || 0) + a.amount);
  });

  var tabMonthKeys = ss.getSheets()
    .map(function (s) { return s.getName(); })
    .filter(function (n) { return MONTH_KEY_RE.test(n); });

  var lastMonth = current;
  if (config.startMonth && config.startMonth > lastMonth) lastMonth = config.startMonth;
  tabMonthKeys.forEach(function (mk) { if (mk > lastMonth) lastMonth = mk; });
  Object.keys(allocByMonth).forEach(function (mk) { if (mk > lastMonth) lastMonth = mk; });

  var monthKeys = [];
  var cursor = config.startMonth || current;
  while (cursor <= lastMonth) {
    monthKeys.push(cursor);
    cursor = addMonthsKey_(cursor, 1);
  }

  tabMonthKeys.concat(Object.keys(allocByMonth)).forEach(function (mk) {
    if (MONTH_KEY_RE.test(mk) && monthKeys.indexOf(mk) < 0) monthKeys.push(mk);
  });
  monthKeys.sort();

  var reviewByMonth = {};
  payments.forEach(function (p) {
    var status = String(p['Status'] || '').trim();
    if (status === 'Allocated') return;
    var paidAt = p['Paid at'];
    if (!(paidAt instanceof Date)) paidAt = parseTimestamp_(paidAt);
    var mk = monthKey_(paidAt);
    reviewByMonth[mk] = (reviewByMonth[mk] || 0) + 1;
  });

  var monthTarget = {};
  monthKeys.forEach(function (mk) {
    var y = parseInt(mk.substring(0, 4), 10);
    var m = parseInt(mk.substring(5, 7), 10);
    monthTarget[mk] = round2_(weekly * sundaysInMonth_(y, m).length);
  });

  var maxCols = 10 + monthKeys.length;
  if (sheet.getMaxColumns() < maxCols) {
    sheet.insertColumnsAfter(sheet.getMaxColumns(), maxCols - sheet.getMaxColumns());
  }

  // Title
  sheet.getRange(1, 1, 1, Math.max(sheet.getMaxColumns(), maxCols)).breakApart();
  sheet.getRange(1, 1, 1, maxCols).merge().setValue('Contribution Ledger - Summary');
  sheet.getRange(1, 1)
    .setFontWeight('bold')
    .setFontSize(14)
    .setFontColor('#FFFFFF')
    .setBackground('#0F766E');
  sheet.setRowHeight(1, 30);
  sheet.getRange(2, 1)
    .setValue('Last rebuilt: ' + Utilities.formatDate(new Date(), TIMEZONE, 'yyyy-MM-dd HH:mm'))
    .setFontColor('#64748B')
    .setFontStyle('italic');

  // Money movement block: what came in, what went out, and what is left.
  sheet.getRange(4, 1).setValue('Money movement')
    .setFontWeight('bold').setFontSize(12).setFontColor('#0F766E');
  sheet.getRange(5, 1, 1, 3).setValues([['Collected', 'Sent', 'Remaining']])
    .setFontWeight('bold').setFontColor('#FFFFFF').setBackground('#134E4A');
  var remainingAllTime = round2_(totalCollected - totalSent);
  sheet.getRange(6, 1, 1, 3)
    .setValues([[totalCollected, totalSent, remainingAllTime]])
    .setFontWeight('bold').setFontSize(14)
    .setNumberFormat('#,##0.00');
  sheet.getRange(6, 3)
    .setFontColor(remainingAllTime >= 0 ? '#0F766E' : '#B91C1C');

  // Monthly block
  sheet.getRange(8, 1).setValue('Monthly overview')
    .setFontWeight('bold').setFontSize(12).setFontColor('#0F766E');

  var monthlyHeaders = [
    'Month', 'Sundays', 'Target / member', 'Members due',
    'Expected', 'Collected', 'Shortfall', 'Unmatched', 'Sent', 'Remaining'
  ];
  var monthlyHeaderRow = 9;
  var firstMonthRow = 10;

  sheet.getRange(monthlyHeaderRow, 1, 1, monthlyHeaders.length)
    .setValues([monthlyHeaders])
    .setFontWeight('bold')
    .setFontColor('#FFFFFF')
    .setBackground('#134E4A');

  var monthlyRows = monthKeys.map(function (mk) {
    var y = parseInt(mk.substring(0, 4), 10);
    var m = parseInt(mk.substring(5, 7), 10);
    var n = sundaysInMonth_(y, m).length;
    var target = monthTarget[mk];
    var dueCount = members.filter(function (m) {
      return memberDueInMonth_(m, mk);
    }).length;
    var expected = round2_(dueCount * target);
    var collected = round2_(allocByMonth[mk] || 0);
    var sent = round2_(sentByMonth[mk] || 0);
    return [
      mk, n, target, dueCount, expected, collected,
      round2_(expected - collected), reviewByMonth[mk] || 0,
      sent, round2_(collected - sent)
    ];
  });

  if (monthlyRows.length) {
    sheet.getRange(firstMonthRow, 1, monthlyRows.length, monthlyHeaders.length)
      .setValues(monthlyRows);

    var currentIndex = monthKeys.indexOf(current);
    if (currentIndex >= 0) {
      sheet.getRange(firstMonthRow + currentIndex, 1, 1, monthlyHeaders.length)
        .setBackground('#F0FDFA');
    }
  }

  var monthlyLast = firstMonthRow + monthlyRows.length - 1;
  if (monthlyRows.length) {
    sheet.getRange(firstMonthRow, 2, monthlyRows.length, 1).setNumberFormat('0');
    sheet.getRange(firstMonthRow, 3, monthlyRows.length, 1).setNumberFormat('#,##0.00');
    sheet.getRange(firstMonthRow, 4, monthlyRows.length, 1).setNumberFormat('0');
    sheet.getRange(firstMonthRow, 5, monthlyRows.length, 1).setNumberFormat('#,##0.00');
    sheet.getRange(firstMonthRow, 6, monthlyRows.length, 1).setNumberFormat('#,##0.00');
    sheet.getRange(firstMonthRow, 7, monthlyRows.length, 1).setNumberFormat('#,##0.00');
    sheet.getRange(firstMonthRow, 8, monthlyRows.length, 1).setNumberFormat('0');
    sheet.getRange(firstMonthRow, 9, monthlyRows.length, 2).setNumberFormat('#,##0.00');
  }

  // Member block
  var memberTitleRow = monthlyLast + 2;
  sheet.getRange(memberTitleRow, 1).setValue('Member ledger')
    .setFontWeight('bold').setFontSize(12).setFontColor('#0F766E');

  var memberHeaderRow = memberTitleRow + 1;
  var memberHeaders = ['Member ID', 'Name']
    .concat(monthKeys)
    .concat(['Total paid', 'Expected to date', 'Balance', 'Status']);

  sheet.getRange(memberHeaderRow, 1, 1, memberHeaders.length)
    .setValues([memberHeaders])
    .setFontWeight('bold')
    .setFontColor('#FFFFFF')
    .setBackground('#134E4A');

  var memberRows = members.map(function (mem) {
    var total = 0;
    var expectedToDate = 0;
    var values = [];

    monthKeys.forEach(function (mk) {
      var value = round2_(allocByMemberMonth[mem.id + '|' + mk] || 0);
      values.push(value);
      total = round2_(total + value);

      if (mk <= current && memberDueInMonth_(mem, mk)) {
        expectedToDate = round2_(expectedToDate + monthTarget[mk]);
      }
    });

    var status;
    if (expectedToDate <= 0) {
      status = total > 0 ? 'Paid ahead' : '-';
    } else if (total <= 0) {
      status = 'Behind';
    } else if (total > expectedToDate) {
      status = 'Paid ahead';
    } else if (total >= expectedToDate) {
      status = 'Paid';
    } else {
      status = 'Partial';
    }

    return [safeText_(mem.id), safeText_(mem.name)]
      .concat(values)
      .concat([total, expectedToDate, round2_(total - expectedToDate), status]);
  });

  if (memberRows.length) {
    sheet.getRange(memberHeaderRow + 1, 1, memberRows.length, memberHeaders.length)
      .setValues(memberRows);

    var totalCol = 3 + monthKeys.length;
    sheet.getRange(memberHeaderRow + 1, 3, memberRows.length, monthKeys.length)
      .setNumberFormat('#,##0.00');
    sheet.getRange(memberHeaderRow + 1, totalCol, memberRows.length, 3)
      .setNumberFormat('#,##0.00');

    var statusCol = totalCol + 3;
    var statusRange = sheet.getRange(memberHeaderRow + 1, statusCol, memberRows.length, 1);
    sheet.setConditionalFormatRules([
      SpreadsheetApp.newConditionalFormatRule()
        .whenTextEqualTo('Paid').setBackground('#D1FAE5').setRanges([statusRange]).build(),
      SpreadsheetApp.newConditionalFormatRule()
        .whenTextEqualTo('Paid ahead').setBackground('#CCFBF1').setRanges([statusRange]).build(),
      SpreadsheetApp.newConditionalFormatRule()
        .whenTextEqualTo('Partial').setBackground('#FEF3C7').setRanges([statusRange]).build(),
      SpreadsheetApp.newConditionalFormatRule()
        .whenTextEqualTo('Behind').setBackground('#FEE2E2').setRanges([statusRange]).build()
    ]);
  }

  var memberLast = memberHeaderRow + memberRows.length;
  var noteRow = memberLast + 2;
  var notes = [
    'MoneyOut holds money sent from the tracked line. Remaining = Collected - Sent.',
    'Expected to date counts only months up to ' + current + '. Future months are shown as paid ahead.',
    'Month tabs are formula views over Allocations. Do not type in them.',
    'Resolve an unknown sender by selecting their row on the Unmatched tab and running ' +
      'Contribution ledger > Resolve unmatched row.',
    'Do not share the Payments tab: it contains raw SMS and phone data.'
  ];
  sheet.getRange(noteRow, 1, notes.length, 1)
    .setValues(notes.map(function (t) { return [t]; }))
    .setFontColor('#64748B')
    .setFontStyle('italic');

  // Layout
  sheet.setColumnWidth(1, 90);
  sheet.setColumnWidth(2, 200);
  for (var i = 0; i < monthKeys.length; i++) sheet.setColumnWidth(3 + i, 85);

  var layoutTotalCol = 3 + monthKeys.length;
  sheet.setColumnWidth(layoutTotalCol, 90);
  sheet.setColumnWidth(layoutTotalCol + 1, 110);
  sheet.setColumnWidth(layoutTotalCol + 2, 90);
  sheet.setColumnWidth(layoutTotalCol + 3, 90);
  sheet.setFrozenRows(monthlyHeaderRow);

  SpreadsheetApp.flush();
}

/* ------------------------------------------------------------------ */
/* Triggers                                                           */
/* ------------------------------------------------------------------ */

function installTriggers() {
  var existing = ScriptApp.getProjectTriggers();
  existing.forEach(function (t) {
    if (t.getHandlerFunction() === 'dailyMaintenance') ScriptApp.deleteTrigger(t);
  });

  ScriptApp.newTrigger('dailyMaintenance')
    .timeBased()
    .atHour(6)
    .everyDays(1)
    .create();

  alert_('Daily maintenance installed',
    'The ledger will ensure the current month tab and refresh the Summary every morning.');
}

function dailyMaintenance() {
  var lock = LockService.getScriptLock();
  var locked = false;
  try {
    lock.waitLock(30000);
    locked = true;
    ensureSetup_();
    buildMonthSheet_(currentMonthKey_(), true);
    rebuildSummary_();
    SpreadsheetApp.flush();
  } finally {
    if (locked) lock.releaseLock();
  }
}

/* ------------------------------------------------------------------ */
/* Config and small helpers                                           */
/* ------------------------------------------------------------------ */

function getConfig_() {
  var out = {
    weekly: WEEKLY_DEFAULT,
    startMonth: LEDGER_START_MONTH_DEFAULT,
    startSunday: dateKey_(firstSundayOfMonthKey_(LEDGER_START_MONTH_DEFAULT)),
    prepayMax: PREPAY_MAX_MONTHS_DEFAULT,
    timezone: TIMEZONE
  };

  var sheet = getSpreadsheet_().getSheetByName(TABS.config);
  if (!sheet) return out;

  var lastRow = sheet.getLastRow();
  if (lastRow < 1) return out;

  var values = sheet.getRange(1, 1, lastRow, 2).getValues();
  values.forEach(function (row) {
    var key = String(row[0] || '').trim().toLowerCase();
    var value = row[1];
    if (!key) return;
    if (/^(key|setting|configuration|config)$/.test(key)) return;

    if (/weekly/.test(key)) {
      var weekly = toNumber_(value);
      if (weekly > 0) out.weekly = weekly;
    }
    if (/start month/.test(key)) {
      var startMonth = value instanceof Date
        ? monthKey_(value)
        : String(value == null ? '' : value).trim();
      if (!MONTH_KEY_RE.test(startMonth)) {
        var parsedStartMonth = parseDate_(startMonth);
        if (parsedStartMonth) startMonth = monthKey_(parsedStartMonth);
      }
      if (MONTH_KEY_RE.test(startMonth)) out.startMonth = startMonth;
    }
    if (/start sunday/.test(key)) {
      var startSunday = dateKey_(value);
      if (startSunday) out.startSunday = startSunday;
    }
    if (/prepay/.test(key)) {
      var prepay = toNumber_(value);
      if (prepay > 0) out.prepayMax = prepay;
    }
    if (/timezone/.test(key)) {
      var tz = String(value || '').trim();
      if (tz) out.timezone = tz;
    }
  });

  if (!out.startSunday) {
    out.startSunday = dateKey_(firstSundayOfMonthKey_(out.startMonth));
  }
  return out;
}

function readMembers_() {
  var out = [];
  sheetObjects_(getSheet_(TABS.members)).forEach(function (o) {
    var id = String(o['Member ID'] || '').trim();
    var name = String(o['Display name'] || '').trim();
    if (!id || !name) return;
    out.push({
      id: id,
      name: name,
      status: String(o['Status'] || 'Active').trim() || 'Active',
      joined: o['Joined'] ? parseDate_(o['Joined']) : null,
      left: o['Left'] ? parseDate_(o['Left']) : null,
      fullPhone: String(o['Full phone'] || '').trim(),
      notes: String(o['Notes'] || '').trim()
    });
  });
  out.sort(function (a, b) { return a.id < b.id ? -1 : a.id > b.id ? 1 : 0; });
  return out;
}

function findMemberById_(id) {
  var wanted = String(id || '').toUpperCase();
  var found = null;
  readMembers_().forEach(function (m) {
    if (m.id.toUpperCase() === wanted) found = m;
  });
  return found;
}

function memberDueInMonth_(member, monthKey) {
  if (!member) return false;

  var status = String(member.status || '').trim().toLowerCase();
  if (status === 'inactive') return false;
  if (status === 'left' && !member.left) return false;

  var joinedKey = member.joined ? monthKey_(member.joined) : '';
  var leftKey = member.left ? monthKey_(member.left) : '';

  if (joinedKey && monthKey < joinedKey) return false;
  if (leftKey && monthKey > leftKey) return false;
  return true;
}

function readIdentities_() {
  var out = [];
  sheetObjects_(getSheet_(TABS.identities)).forEach(function (o) {
    var memberId = String(o['Member ID'] || '').trim();
    var name = normalizeNameKeepParens_(o['Normalised name'] || '');
    if (!memberId || !name) return;
    out.push({
      row: o._row,
      id: String(o['Identity ID'] || '').trim(),
      memberId: memberId,
      name: name,
      mask: normalizeMask_(o['Masked number'] || ''),
      fullPhone: String(o['Full number'] || '').trim(),
      source: String(o['Source'] || '').trim(),
      confidence: String(o['Confidence'] || '').trim()
    });
  });
  return out;
}

function readAllocations_() {
  var out = [];
  sheetObjects_(getSheet_(TABS.allocations)).forEach(function (o) {
    var receipt = String(o['Receipt'] || '').trim();
    var memberId = String(o['Member ID'] || '').trim();
    if (!receipt || !memberId) return;

    var slotDate = o['Slot date (Sunday)'];
    if (!(slotDate instanceof Date)) slotDate = parseDate_(slotDate);
    if (!slotDate || isNaN(slotDate.getTime())) return;

    var reversedRaw = o['Reversed'];
    var isReversed = /^yes$/i.test(String(reversedRaw == null ? '' : reversedRaw).trim());
    var month = o['Month key'];
    if (month instanceof Date) month = monthKey_(month);
    else month = String(month == null ? '' : month).trim();
    if (!MONTH_KEY_RE.test(month)) month = monthKey_(slotDate);

    out.push({
      receipt: receipt,
      memberId: memberId,
      slotDate: slotDate,
      month: month,
      amount: round2_(toNumber_(o['Amount'])),
      reversed: isReversed ? 'Yes' : ''
    });
  });
  return out;
}

function findMemberByName_(rawName) {
  var aliases = nameAliases_(rawName);
  if (!aliases.length) return null;

  var members = readMembers_();
  var matches = members.filter(function (m) {
    return intersects_(aliases, nameAliases_(m.name));
  });

  if (matches.length === 1) return matches[0];
  if (matches.length > 1) return null;
  return createMemberFromName_(rawName, members);
}

function createMemberFromName_(rawName, members) {
  var displayName = cleanDisplayName_(rawName);
  if (!displayName) return null;

  var id = nextMemberId_(members);
  var joined = firstSundayOfMonthKey_(getConfig_().startMonth);

  getSheet_(TABS.members).appendRow([
    id, safeText_(displayName), 'Active', joined, '', '', 'Imported'
  ]);

  var rows = nameAliases_(displayName).map(function (alias) {
    return [newId_('I'), id, alias, '', '', 'Import', 'Name only'];
  });

  if (rows.length) {
    var sheet = getSheet_(TABS.identities);
    var start = sheet.getLastRow() + 1;
    sheet.getRange(start, 1, rows.length, IDENTITY_HEADERS.length).setValues(rows);
  }

  return {
    id: id,
    name: displayName,
    status: 'Active',
    joined: joined,
    left: null,
    fullPhone: '',
    notes: 'Imported'
  };
}

function nextMemberId_(members) {
  var max = 0;
  members.forEach(function (m) {
    var match = /^M(\d+)$/i.exec(m.id);
    if (match) max = Math.max(max, parseInt(match[1], 10));
  });
  return 'M' + pad3_(max + 1);
}

function cleanDisplayName_(raw) {
  var s = String(raw || '').replace(/\s+/g, ' ').trim();
  if (!s) return s;
  if (s === s.toUpperCase() || s === s.toLowerCase()) {
    s = s.toLowerCase().replace(/(^|[\s(\/\-'])([a-z])/g, function (m, p, c) {
      return p + c.toUpperCase();
    });
  }
  return s;
}

function aliasesIntersect_(a, b) {
  return intersects_(nameAliases_(a), nameAliases_(b));
}

function intersects_(a, b) {
  for (var i = 0; i < a.length; i++) {
    if (b.indexOf(a[i]) >= 0) return true;
  }
  return false;
}

function nameAliases_(raw) {
  var s = String(raw || '');
  var noParens = s.replace(/\([^)]*\)/g, ' ');
  return unique_([normalizeNameKeepParens_(s), normalizeName_(noParens)]);
}

function normalizeName_(raw) {
  return String(raw || '')
    .toUpperCase()
    .replace(/\([^)]*\)/g, ' ')
    .replace(/\b(MR|MRS|MS|MISS|DR|PROF|HON)\b\.?/g, ' ')
    .replace(/[^A-Z0-9 ]+/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

function normalizeNameKeepParens_(raw) {
  return String(raw || '')
    .toUpperCase()
    .replace(/[()]/g, ' ')
    .replace(/\b(MR|MRS|MS|MISS|DR|PROF|HON)\b\.?/g, ' ')
    .replace(/[^A-Z0-9 ]+/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

function normalizeMask_(raw) {
  var v = String(raw || '').toUpperCase().replace(/[^0-9*]/g, '');
  if (v.indexOf('254') === 0) v = '0' + v.substring(3);
  if (v.length === 9 && v.charAt(0) !== '0') v = '0' + v;
  return v;
}

function maskMatches_(a, b) {
  if (!a || !b) return false;
  if (a === b) return true;

  var visibleA = a.replace(/\*/g, '').length;
  var visibleB = b.replace(/\*/g, '').length;
  if (visibleA < 6 || visibleB < 6) return false;

  function patternMatches(pattern, value) {
    if (pattern.indexOf('*') < 0) return pattern === value;
    var re = new RegExp('^' + pattern.split('*').map(escapeRegExp_).join('.*') + '$');
    return re.test(value);
  }

  return patternMatches(a, b) || patternMatches(b, a);
}

function escapeRegExp_(s) {
  return String(s).replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
}

function unique_(arr) {
  var seen = {};
  var out = [];
  arr.forEach(function (v) {
    var key = String(v || '');
    if (key && !seen[key]) {
      seen[key] = true;
      out.push(v);
    }
  });
  return out;
}

function sheetObjects_(sheet) {
  var lastRow = sheet.getLastRow();
  var lastCol = sheet.getLastColumn();
  if (lastRow < 2 || lastCol < 1) return [];

  var values = sheet.getRange(1, 1, lastRow, lastCol).getValues();
  var headers = values[0].map(function (h) { return String(h || '').trim(); });
  var out = [];

  for (var r = 1; r < values.length; r++) {
    var row = values[r];
    if (row.join('').trim() === '') continue;
    var o = { _row: r + 1 };
    for (var c = 0; c < headers.length; c++) {
      if (headers[c]) o[headers[c]] = row[c];
    }
    out.push(o);
  }
  return out;
}

function buildReceiptIndex_() {
  var sheet = getSheet_(TABS.payments);
  var lastRow = sheet.getLastRow();
  var index = {};
  if (lastRow < 2) return index;

  var values = sheet.getRange(2, 1, lastRow - 1, 1).getValues();
  for (var i = 0; i < values.length; i++) {
    var receipt = String(values[i][0] || '').trim();
    if (receipt) index[receipt] = i + 2;
  }
  return index;
}

function getSpreadsheet_() {
  var ss = SpreadsheetApp.getActiveSpreadsheet();
  if (!ss) throw new Error('Open this script from the Google Sheet: Extensions > Apps Script.');
  return ss;
}

function getSheet_(name) {
  var sheet = getSpreadsheet_().getSheetByName(name);
  if (!sheet) throw new Error('Missing tab "' + name + '". Run Contribution ledger > Setup / repair sheets.');
  return sheet;
}

function findSheet_(names) {
  var ss = getSpreadsheet_();
  for (var i = 0; i < names.length; i++) {
    var sheet = ss.getSheetByName(names[i]);
    if (sheet) return sheet;
  }

  var sheets = ss.getSheets();
  for (var s = 0; s < sheets.length; s++) {
    var actual = sheets[s].getName().toLowerCase();
    for (var j = 0; j < names.length; j++) {
      if (actual === names[j].toLowerCase()) return sheets[s];
    }
  }
  return null;
}

function parseBody_(e) {
  try {
    var raw = (e && e.postData && e.postData.contents) || '{}';
    return JSON.parse(raw);
  } catch (err) {
    return null;
  }
}

function parseTimestamp_(value) {
  if (value instanceof Date && !isNaN(value.getTime())) return value;

  if (typeof value === 'number') {
    if (value > 100000000000) return new Date(value);
    if (value > 20000 && value < 80000) {
      return new Date((value - 25569) * 86400000 + 12 * 3600000);
    }
    return new Date(value);
  }

  var parsed = parseDate_(value);
  if (parsed && !isNaN(parsed.getTime())) {
    var text = String(value || '');
    var hasTime = /\b\d{1,2}:\d{2}/.test(text);
    var dateOnly = parseDateKey_(text);
    if (dateOnly && !hasTime) return dateOnly;
    return parsed;
  }

  return new Date();
}

function parseDate_(value) {
  if (value instanceof Date && !isNaN(value.getTime())) return value;

  if (typeof value === 'number') {
    if (value > 20000 && value < 80000) {
      return new Date((value - 25569) * 86400000 + 12 * 3600000);
    }
    var numeric = new Date(value);
    return isNaN(numeric.getTime()) ? null : numeric;
  }

  var s = String(value || '').trim();
  if (!s) return null;

  if (/^\d{12,}$/.test(s)) return new Date(Number(s));
  if (/^\d{10}$/.test(s)) return new Date(Number(s) * 1000);

  var hasTime = /\b\d{1,2}:\d{2}/.test(s);
  var iso = parseDateKey_(s);
  if (iso) {
    if (!hasTime) return iso;
    var full = new Date(s);
    return isNaN(full.getTime()) ? iso : full;
  }

  var dmy = /^(\d{1,2})\/(\d{1,2})\/(\d{2,4})/.exec(s);
  if (dmy) {
    var year = parseInt(dmy[3], 10);
    if (year < 100) year += 2000;
    return new Date(Date.UTC(year, parseInt(dmy[2], 10) - 1, parseInt(dmy[1], 10), 12, 0, 0));
  }

  var parsed = new Date(s);
  return isNaN(parsed.getTime()) ? null : parsed;
}

function parseDateKey_(value) {
  var match = /^(\d{4})-(\d{2})-(\d{2})/.exec(String(value || ''));
  if (!match) return null;
  return new Date(Date.UTC(
    parseInt(match[1], 10),
    parseInt(match[2], 10) - 1,
    parseInt(match[3], 10),
    12, 0, 0
  ));
}

function dateKey_(date) {
  var value = date instanceof Date ? date : parseDate_(date);
  if (!value || isNaN(value.getTime())) return '';
  return Utilities.formatDate(value, TIMEZONE, 'yyyy-MM-dd');
}

function monthKey_(date) {
  var value = date instanceof Date ? date : parseDate_(date);
  if (!value || isNaN(value.getTime())) return '';
  return Utilities.formatDate(value, TIMEZONE, 'yyyy-MM');
}

function dateOnlyUtc_(date) {
  var value = date instanceof Date ? date : parseTimestamp_(date);
  var key = Utilities.formatDate(value, TIMEZONE, 'yyyy-MM-dd');
  var parts = key.split('-');
  return new Date(Date.UTC(
    parseInt(parts[0], 10),
    parseInt(parts[1], 10) - 1,
    parseInt(parts[2], 10),
    12, 0, 0
  ));
}

function currentMonthKey_() {
  return Utilities.formatDate(new Date(), TIMEZONE, 'yyyy-MM');
}

function addMonthsKey_(monthKey, count) {
  var year = parseInt(monthKey.substring(0, 4), 10);
  var month = parseInt(monthKey.substring(5, 7), 10);
  var total = year * 12 + (month - 1) + count;
  var newYear = Math.floor(total / 12);
  var newMonth = total - newYear * 12 + 1;
  return String(newYear) + '-' + pad2_(newMonth);
}

function firstDayOfMonthKey_(monthKey) {
  return parseDateKey_(monthKey + '-01');
}

function sundaysInMonth_(year, month) {
  var daysInMonth = new Date(Date.UTC(year, month, 0, 12, 0, 0)).getUTCDate();
  var firstDow = new Date(Date.UTC(year, month - 1, 1, 12, 0, 0)).getUTCDay();
  var firstSunday = 1 + ((7 - firstDow) % 7);
  var out = [];
  for (var day = firstSunday; day <= daysInMonth; day += 7) {
    out.push(new Date(Date.UTC(year, month - 1, day, 12, 0, 0)));
  }
  return out;
}

function firstSundayOfMonth_(year, month) {
  var sundays = sundaysInMonth_(year, month);
  return sundays.length ? sundays[0] : null;
}

function firstSundayOfMonthKey_(monthKey) {
  var year = parseInt(monthKey.substring(0, 4), 10);
  var month = parseInt(monthKey.substring(5, 7), 10);
  return firstSundayOfMonth_(year, month);
}

function lastSundayOfMonthKey_(monthKey) {
  var year = parseInt(monthKey.substring(0, 4), 10);
  var month = parseInt(monthKey.substring(5, 7), 10);
  var sundays = sundaysInMonth_(year, month);
  return sundays.length ? sundays[sundays.length - 1] : null;
}

function weekNumberInMonth_(date) {
  return Math.floor((date.getUTCDate() - 1) / 7) + 1;
}

function addDays_(date, days) {
  return new Date(date.getTime() + days * 86400000);
}

function monthLabel_(monthKey) {
  var year = parseInt(monthKey.substring(0, 4), 10);
  var month = parseInt(monthKey.substring(5, 7), 10);
  return Utilities.formatDate(new Date(Date.UTC(year, month - 1, 1, 12, 0, 0)), TIMEZONE, 'MMMM yyyy');
}

function columnLetter_(number) {
  var letter = '';
  var n = number;
  while (n > 0) {
    var remainder = (n - 1) % 26;
    letter = String.fromCharCode(65 + remainder) + letter;
    n = Math.floor((n - 1) / 26);
  }
  return letter;
}

function safeText_(value) {
  var s = String(value == null ? '' : value);
  return /^\s*[=+\-@]/.test(s) ? "'" + s : s;
}

function toNumber_(value) {
  if (typeof value === 'number') return isFinite(value) ? value : 0;
  var cleaned = String(value == null ? '' : value).replace(/[^0-9.\-]/g, '');
  var number = parseFloat(cleaned);
  return isFinite(number) ? number : 0;
}

function round2_(value) {
  return Math.round((Number(value) + Number.EPSILON) * 100) / 100;
}

function pad2_(value) {
  return value < 10 ? '0' + value : String(value);
}

function pad3_(value) {
  if (value < 10) return '00' + value;
  if (value < 100) return '0' + value;
  return String(value);
}

function newId_(prefix) {
  return prefix + '-' + Utilities.getUuid();
}

function json_(payload) {
  return ContentService
    .createTextOutput(JSON.stringify(payload))
    .setMimeType(ContentService.MimeType.JSON);
}

function alert_(title, message) {
  try {
    var ui = SpreadsheetApp.getUi();
    ui.alert(title, message, ui.ButtonSet.OK);
  } catch (err) {
    Logger.log(title + ': ' + message);
  }
}

function confirm_(title, message) {
  try {
    var ui = SpreadsheetApp.getUi();
    return ui.alert(title, message, ui.ButtonSet.YES_NO) === ui.Button.YES;
  } catch (err) {
    return true;
  }
}
