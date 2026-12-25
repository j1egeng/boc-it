// Real Chrome Playwright UI verification for Batch D (Rework R2).
// Verifies:
//   - disabled mode: edit/{id} hides the re-review banner completely.
//   - enabled mode:
//       1) edit/{id} displays accurate re-review banner mentioning snapshot & critical attachment conditions;
//       2) real browser submit on edit/{id} (with optional <input type="file" name="10"> left empty!) while
//          modifying critical field #11 succeeds cleanly and routes to usertask2;
//       3) reviewer opens detail/{id} and #comment-list visibly renders the system re-review remark;
//       4) XSS check: commentRenderer.renderComment renders HTML payloads in resubmit remarks strictly as escaped text.
const { chromium } = require('playwright-core');
const fs = require('fs');

const BASE = 'http://127.0.0.1:8082/it/';
const mode = process.argv[2]; // 'enabled' or 'disabled'
const appId = process.argv[3];
const outFile = process.argv[4];

function findChrome() {
  const candidates = [
    process.env.CHROME_PATH,
    'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe',
    'C:\\Program Files (x86)\\Google\\Chrome\\Application\\chrome.exe',
    'C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe',
    'C:\\Program Files\\Microsoft\\Edge\\Application\\msedge.exe',
  ].filter(Boolean);
  for (const c of candidates) {
    if (fs.existsSync(c)) return c;
  }
  throw new Error('No Chrome/Edge executable found');
}

async function login(page, username) {
  await page.goto(BASE + 'login', { waitUntil: 'networkidle' });
  await page.fill('input[name="username"]', username);
  await page.fill('input[name="password"]', 'BocitDemo8!');
  await Promise.all([
    page.waitForNavigation({ waitUntil: 'networkidle' }),
    page.click('#btnSubmit'),
  ]);
}

(async () => {
  const browser = await chromium.launch({ executablePath: findChrome(), headless: true });
  const result = { mode, appId: Number(appId) };
  try {
    const ctx = await browser.newContext();
    const page = await ctx.newPage();
    await login(page, 'admin');

    await page.goto(BASE + `bdap/bdapApp/edit/${appId}`, { waitUntil: 'networkidle' });
    await page.waitForSelector('#form-body input, #form-body textarea', { timeout: 10000 });
    const editText = await page.innerText('body');
    result.editHasRereviewBanner = editText.includes('复审提示');
    result.editHasSnapshotClause = editText.includes('审批快照') && editText.includes('关键附件');
    result.editHasUploadInput = (await page.locator('input[type="file"][name="10"]').count()) > 0;

    if (mode === 'disabled') {
      if (result.editHasRereviewBanner) {
        throw new Error('Disabled mode STILL shows re-review banner in real browser!');
      }
    } else {
      if (!result.editHasRereviewBanner || !result.editHasSnapshotClause) {
        throw new Error('Enabled mode missing accurate re-review banner in real browser!');
      }
      // Edit critical field #11 and supplement field #2 in real browser (leaving upload #10 empty) and submit.
      await page.fill('[name="11"]', '浏览器修改关键权限');
      await page.fill('[name="2"]', '浏览器提交补充说明');

      const [postResp] = await Promise.all([
        page.waitForResponse(r => r.url().includes('/bdap/bdapApp/edit/3') && r.request().method() === 'POST', { timeout: 15000 }),
        (async () => {
          await page.click('#submit');
          await page.waitForSelector('.layui-layer-btn0', { timeout: 5000 });
          await page.click('.layui-layer-btn0');
        })(),
      ]);
      const postJson = await postResp.json();
      result.browserSubmitResponse = postJson;
      if (postJson.code !== 0 || Number(postJson.data) !== Number(appId)) {
        throw new Error('Browser resubmit failed: ' + JSON.stringify(postJson));
      }

      // Open detail/{appId} as reviewer in fresh browser context and verify system re-review remark is visibly rendered!
      const ctx2 = await browser.newContext();
      const page2 = await ctx2.newPage();
      await login(page2, 'reviewer');
      await page2.goto(BASE + `bdap/bdapApp/detail/${appId}`, { waitUntil: 'networkidle' });
      await page2.waitForSelector('#comment-list .comment-container', { timeout: 10000 });
      const detailText = await page2.innerText('body');
      const timelineText = await page2.innerText('#comment-list');
      result.detailShowsUpdatedCriticalField = detailText.includes('浏览器修改关键权限');
      result.browserTimelineRendersResubmitRemark =
        timelineText.includes('系统说明：') &&
        timelineText.includes('补充材料涉及关键变更') &&
        timelineText.includes('CRITICAL_FIELD_CHANGED:11');

      if (!result.detailShowsUpdatedCriticalField) {
        throw new Error('Detail page does not show updated critical field!');
      }
      if (!result.browserTimelineRendersResubmitRemark) {
        throw new Error('Detail page comment timeline did not render resubmit re-review remark: ' + timelineText);
      }

      // XSS safety check on commentRenderer.renderComment for resubmit remarks.
      const xssSafe = await page2.evaluate(() => {
        window.__xssTriggered = false;
        commentRenderer.renderComment([{
          assignGroup: 'ITD',
          assignee: 'admin',
          createdTime: '2026-12-25 12:00:00',
          createdBy: 'admin',
          actionEvent: 'resubmit',
          actionType: '3',
          remarks: '<img src=x onerror="window.__xssTriggered=true">XSS_TEST_LITERAL',
        }]);
        const imgs = document.querySelectorAll('#comment-list img').length;
        const text = document.querySelector('#comment-list').innerText;
        return { triggered: Boolean(window.__xssTriggered), imgs, literalRendered: text.includes('<img src=x') && text.includes('XSS_TEST_LITERAL') };
      });
      result.xssCheck = xssSafe;
      if (xssSafe.triggered || xssSafe.imgs > 0 || !xssSafe.literalRendered) {
        throw new Error('XSS check failed: ' + JSON.stringify(xssSafe));
      }
      await ctx2.close();
    }
    await ctx.close();
  } finally {
    await browser.close();
  }
  if (outFile) {
    fs.writeFileSync(outFile, JSON.stringify(result, null, 2) + '\n', 'utf-8');
  }
  console.log('PASS verify_rereview_ui:', JSON.stringify(result));
})().catch(err => {
  console.error(err);
  process.exit(1);
});
