// Called by verify_notifications.py --ui. All requests stay on the loopback demo.
const {chromium} = require('playwright-core');
const assert = require('assert').strict;
const [id, ref] = process.argv.slice(2);
const base = 'http://127.0.0.1:8082/it/';

(async () => {
    const browser = await chromium.launch({channel: 'chrome', headless: true});
    try {
        const page = await browser.newPage({viewport: {width: 1366, height: 820}});
        page.setDefaultTimeout(9000);
        await page.route('**/*', r => r.request().url().startsWith(base) ? r.continue() : r.abort());
        const login = await page.request.post(base + 'login', {form: {
            username: 'reviewer', password: 'BocitDemo8!', rememberMe: 'false'
        }});
        assert.equal((await login.json()).code, 0);
        await page.goto(base + 'index');
        await page.locator('#approval-count').waitFor();
        const before = Number(await page.locator('#approval-count').innerText());
        assert(before > 0);
        await page.locator('#approval-bell').click();
        const item = page.locator('#approval-items button.fresh').filter({hasText: ref});
        await item.waitFor();
        assert((await item.innerText()).includes('超时催办'));
        if (process.env.INBOX_SCREENSHOT) await page.screenshot({path: process.env.INBOX_SCREENSHOT});
        await item.click();
        const frame = page.frameLocator('iframe[src$="/detail/' + id + '"]');
        await frame.locator('#accept').waitFor();
        await page.waitForFunction(n => Number(document.querySelector('#approval-count').textContent) === n, before - 1);
        console.log('PASS browser badge, overdue message, opened correct approval, unread reduced by 1');
    } finally {
        await browser.close();
    }
})().catch(e => {console.error(e.message); process.exitCode = 1;});
