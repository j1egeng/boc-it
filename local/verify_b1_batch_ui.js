// Called by verify_b1.py --ui against a mixed batch of DONE, PENDING, MANUAL, and REJECTED applications.
const {chromium} = require("playwright-core");
const assert = require("assert").strict;

const items = JSON.parse(process.argv[2]);
const base = "http://127.0.0.1:8082/it/";

(async () => {
    const browser = await chromium.launch({channel: "chrome", headless: true});
    try {
        const page = await browser.newPage();
        await page.route("**/*", route => route.request().url().startsWith(base) ? route.continue() : route.abort());

        const login = await page.request.post(base + "login", {form: {
            username: "reviewer", password: "BocitDemo8!", rememberMe: "false"
        }});
        assert.equal((await login.json()).code, 0);

        let processAllPosts = 0;
        const recoveryReads = {};
        page.on("request", req => {
            if (req.method() === "POST" && req.url().includes("/bdap/bdapApp/processAll")) {
                processAllPosts++;
            }
            const m = req.url().match(/\/bdap\/bdapApp\/recovery\/([0-9a-f-]{36})$/);
            if (req.method() === "GET" && m) {
                recoveryReads[m[1]] = (recoveryReads[m[1]] || 0) + 1;
            }
        });

        await page.goto(base + "bdap/bdapApp/processing");
        await page.waitForFunction(() => typeof window.approval === "object" && typeof approval.submit === "function",
            null, {timeout: 10000});

        // Submit mixed batch once through approval.js (no auto-resubmit allowed).
        await page.evaluate(payload => {
            window.__batchDoneCallbackFired = false;
            approval.submit("processAll", payload, () => { window.__batchDoneCallbackFired = true; }, true);
        }, items);

        await page.locator("#approval-batch-panel").waitFor({state: "visible", timeout: 10000});

        const [okItem, pendItem, manItem, rejItem] = items;
        // 1. Verify full-success callback was NOT mistakenly fired on HTTP 200 mixed failure.
        assert.equal(await page.evaluate(() => window.__batchDoneCallbackFired), false);

        // 2. Verify all 4 distinct states and requestIds are displayed in the batch panel.
        for (const [it, expectedState, expectedLabel] of [
            [okItem, "DONE", "成功"],
            [pendItem, "PENDING", "待查"],
            [manItem, "MANUAL", "人工"],
            [rejItem, "REJECTED", "拒绝"],
        ]) {
            const row = page.locator(`#approval-batch-panel tr[data-request-id="${it.requestId}"]`);
            await row.waitFor({state: "visible", timeout: 5000});
            const actualState = await row.getAttribute("data-state");
            // PENDING may already transition to DONE quickly; allow DONE only for pendItem after initial render.
            if (it === pendItem) {
                assert(["PENDING", "DONE"].includes(actualState), actualState);
            } else {
                assert.equal(actualState, expectedState);
                assert((await row.textContent()).includes(expectedLabel), await row.textContent());
            }
            assert((await row.textContent()).includes(it.requestId));
        }

        // 3. Click per-item status lookup button for the MANUAL item -> GET /recovery/{manKey}, no POST.
        const manBtn = page.locator(`#approval-batch-panel button[data-query-request="${manItem.requestId}"]`);
        await manBtn.waitFor({state: "visible", timeout: 5000});
        await manBtn.click();
        await page.waitForFunction(id => {
            const tr = document.querySelector(`#approval-batch-panel tr[data-request-id="${id}"]`);
            return tr && tr.getAttribute("data-state") === "MANUAL";
        }, manItem.requestId, {timeout: 8000});
        await page.waitForTimeout(300);
        assert((recoveryReads[manItem.requestId] || 0) >= 1, recoveryReads);

        // 4. Wait for the PENDING item to resolve to DONE via GET-only polling.
        await page.waitForFunction(id => {
            const tr = document.querySelector(`#approval-batch-panel tr[data-request-id="${id}"]`);
            return tr && tr.getAttribute("data-state") === "DONE";
        }, pendItem.requestId, {timeout: 20000});
        assert((recoveryReads[pendItem.requestId] || 0) >= 1, recoveryReads);
        assert.equal(processAllPosts, 1, "Batch must never auto-resubmit processAll");

        // 5. Reload page and verify unresolved MANUAL requestId is still recoverable from tracked panel.
        await page.reload();
        const trackedRow = page.locator(`#approval-tracked-panel tr[data-tracked-request="${manItem.requestId}"]`);
        await trackedRow.waitFor({state: "visible", timeout: 8000});
        assert.equal(await trackedRow.getAttribute("data-state"), "MANUAL");
        assert.equal(processAllPosts, 1);

        console.log(
            "PASS browser batch UI: processAll POSTs=" + processAllPosts +
            ", pending GET reads=" + recoveryReads[pendItem.requestId] +
            ", manual GET reads=" + recoveryReads[manItem.requestId] +
            ", tracked reload preserved MANUAL requestId"
        );
    } finally {
        await browser.close();
    }
})().catch(err => {
    console.error(err.stack || err.message);
    process.exitCode = 1;
});
