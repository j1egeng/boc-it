// Comprehensive real-Chrome Playwright verification for B1 rework (B1-R1 & B1-R2).
// Mode 1 ("real-batch"): submits 21 real PENDING items once, verifies 0 lost before/after reload,
//   waits for caller to clear relay fault, then verifies DONE cleanup via GET-only recovery queries.
// Mode 2 ("edge-suite"): verifies 20/21/50/100 boundaries, multi-batch >100 accumulation (65+55=120),
//   query abort & not-found -> UNKNOWN (never DONE), poll limit reached -> PENDING (0 POSTs),
//   network drop on JSON batch / FormData / serialized form string / plain object (0 sensitive leakage),
//   per-user isolation (reviewer vs reviewer2 in same browser tab), storage failure fallback & export,
//   and DONE cleanup with 0 auto-resubmit.
const {chromium} = require("playwright-core");
const assert = require("assert").strict;

const mode = process.argv[2];
const base = "http://127.0.0.1:8082/it/";
const demoPassword = process.env.BOCIT_DEMO_PASSWORD || "BocitDemo8!";

async function loginAs(page, username) {
    const r = await page.request.post(base + "login", {
        form: {username, password: demoPassword, rememberMe: "false"}
    });
    const body = await r.json();
    assert.equal(body.code, 0, `login failed for ${username}: ${JSON.stringify(body)}`);
}

async function openProcessing(page) {
    await page.goto(base + "bdap/bdapApp/processing");
    await page.waitForFunction(() => typeof window.approval === "object" && typeof approval.submit === "function",
        null, {timeout: 15000});
}

async function runRealBatch21(items) {
    const browser = await chromium.launch({channel: "chrome", headless: true});
    try {
        const page = await browser.newPage();
        await page.route("**/*", r => r.request().url().startsWith(base) ? r.continue() : r.abort());
        await loginAs(page, "reviewer");

        let postCount = 0;
        page.on("request", req => {
            if (req.method() === "POST" && req.url().includes("/processAll")) postCount++;
        });

        await openProcessing(page);
        const actorId = await page.evaluate(() => window.BOCIT_ACTOR_ID);
        assert.equal(actorId, 2, "reviewer BOCIT_ACTOR_ID must be 2");

        const respPromise = page.waitForResponse(r => r.url().includes("/processAll") && r.request().method() === "POST", {timeout: 30000});
        await page.evaluate(data => approval.submit("processAll", data, () => {}, true), items);
        const answer = await (await respPromise).json();

        await page.waitForFunction(n => document.querySelectorAll("#approval-batch-panel tbody tr").length === n, items.length, {timeout: 15000});
        const pending = answer.items.filter(it => it.state === "PENDING");
        assert.equal(pending.length, items.length, `Expected all ${items.length} items PENDING, got ${pending.length}`);

        const beforeIds = await page.evaluate(() => approval.tracked().map(x => x.requestId));
        const expectedSet = new Set(pending.map(it => it.requestId));
        const missingBefore = [...expectedSet].filter(id => !beforeIds.includes(id));
        assert.equal(missingBefore.length, 0, `Missing before reload: ${missingBefore}`);

        // Reload page and confirm EVERY unfinished requestId is preserved (0 lost!).
        await page.reload();
        await page.waitForFunction(() => typeof window.approval === "object", null, {timeout: 15000});
        const afterIds = await page.evaluate(() => approval.tracked().map(x => x.requestId));
        const panelRows = await page.locator("#approval-tracked-panel tbody tr").count();
        const missingAfter = [...expectedSet].filter(id => !afterIds.includes(id));

        const summary = {
            postCount,
            actorId,
            submitted: items.length,
            pendingReturned: pending.length,
            trackedBeforeReload: beforeIds.length,
            trackedAfterReload: afterIds.length,
            panelRowsAfterReload: panelRows,
            missingBeforeReload: missingBefore.length,
            missingAfterReload: missingAfter.length,
            exactSetMatch: missingAfter.length === 0 && afterIds.filter(id => expectedSet.has(id)).length === items.length,
        };
        console.log(JSON.stringify(summary));
        assert.equal(postCount, 1, "Must send processAll POST exactly once");
        assert.equal(missingAfter.length, 0, "Zero unfinished requestIds may be lost after reload");
        assert.equal(panelRows, afterIds.length);
    } finally {
        await browser.close();
    }
}

async function runRealBatchCleanup(requestIds) {
    // Verify querying settled DONE operations removes them from tracked storage and persists cleanup across reload.
    const browser = await chromium.launch({channel: "chrome", headless: true});
    try {
        const page = await browser.newPage();
        await page.route("**/*", r => r.request().url().startsWith(base) ? r.continue() : r.abort());
        await loginAs(page, "reviewer");
        let mutationPosts = 0;
        page.on("request", req => {
            const u = req.url();
            if (req.method() === "POST" && u.includes("/bdap/bdapApp/") && !u.includes("/list")) mutationPosts++;
        });
        await openProcessing(page);
        // Seed tracked list with those 21 requestIds as PENDING, then query each via GET /recovery/{id} -> DONE -> cleaned.
        await page.evaluate(ids => {
            sessionStorage.clear();
            approval.renderBatchResult(ids.map((id, i) => ({requestId: id, appId: i + 1, state: "MANUAL"})), {autoPoll: false});
        }, requestIds);
        assert.equal(await page.evaluate(() => approval.tracked().length), requestIds.length);

        await page.evaluate(async ids => {
            for (const id of ids) {
                await new Promise(resolve => approval.queryStatus(id, () => resolve()));
            }
        }, requestIds);

        const afterQuery = await page.evaluate(() => approval.tracked().length);
        await page.reload();
        await page.waitForFunction(() => typeof window.approval === "object", null, {timeout: 15000});
        const afterReload = await page.evaluate(() => approval.tracked().length);
        const panelCount = await page.locator("#approval-tracked-panel").count();

        console.log(JSON.stringify({cleanedChecked: requestIds.length, afterQuery, afterReload, panelCount, mutationPosts}));
        assert.equal(afterQuery, 0, "All DONE items must be removed from tracked storage");
        assert.equal(afterReload, 0, "Cleanup must persist after reload");
        assert.equal(panelCount, 0, "Tracked panel must disappear when 0 unfinished items remain");
        assert.equal(mutationPosts, 0, "Status lookup must never issue approval mutation POST");
    } finally {
        await browser.close();
    }
}

async function runEdgeSuite() {
    const browser = await chromium.launch({channel: "chrome", headless: true});
    const report = {};
    try {
        const page = await browser.newPage();
        let recoveryMode = "abort"; // "abort" | "notfound" | "retry" | "done"
        let recoveryHits = 0;
        let postAttempts = 0;

        await page.route("**/*", route => {
            const req = route.request();
            const u = req.url();
            if (!u.startsWith(base)) return route.abort();
            if (req.method() === "POST" && (u.includes("/processAll") || u.includes("/probeForm") || u.includes("/submit-check-form/") || u.includes("/claim/"))) {
                postAttempts++;
                return route.abort();
            }
            if (req.method() === "GET" && u.includes("/bdap/bdapApp/recovery/")) {
                recoveryHits++;
                if (recoveryMode === "abort") return route.abort();
                if (recoveryMode === "notfound") {
                    return route.fulfill({status: 200, contentType: "application/json", body: JSON.stringify({code: 500, msg: "未找到操作记录"})});
                }
                if (recoveryMode === "retry") {
                    const id = u.split("/recovery/")[1];
                    return route.fulfill({status: 200, contentType: "application/json", body: JSON.stringify({code: 0, data: {request_id: id, app_id: 501, state: "RETRY"}})});
                }
                if (recoveryMode === "done") {
                    const id = u.split("/recovery/")[1];
                    return route.fulfill({status: 200, contentType: "application/json", body: JSON.stringify({code: 0, data: {request_id: id, app_id: 501, state: "DONE"}})});
                }
            }
            return route.continue();
        });

        await loginAs(page, "reviewer");

        // 1. Batch boundaries: 20, 21, 50, 100 -> 0 lost before and after reload.
        report.boundaries = [];
        for (const n of [20, 21, 50, 100]) {
            await openProcessing(page);
            const expectedIds = await page.evaluate(count => {
                sessionStorage.clear();
                const items = Array.from({length: count}, (_, i) => ({
                    requestId: crypto.randomUUID(),
                    appId: i + 1,
                    state: i % 2 === 0 ? "PENDING" : "MANUAL",
                }));
                approval.renderBatchResult(items, {autoPoll: false});
                return items.map(it => it.requestId);
            }, n);
            const before = await page.evaluate(() => approval.tracked().map(x => x.requestId));
            await openProcessing(page);
            const after = await page.evaluate(() => approval.tracked().map(x => x.requestId));
            const missing = expectedIds.filter(id => !after.includes(id)).length;
            report.boundaries.push({input: n, before: before.length, afterReload: after.length, missing});
            assert.equal(before.length, n);
            assert.equal(after.length, n);
            assert.equal(missing, 0);
        }

        // 2. Multi-batch accumulation > 100 (65 + 55 = 120 unfinished items across two batches).
        await openProcessing(page);
        const multiExpected = await page.evaluate(() => {
            sessionStorage.clear();
            const b1 = Array.from({length: 65}, (_, i) => ({requestId: crypto.randomUUID(), appId: 1000 + i, state: "PENDING"}));
            const b2 = Array.from({length: 55}, (_, i) => ({requestId: crypto.randomUUID(), appId: 2000 + i, state: "MANUAL"}));
            approval.renderBatchResult(b1, {autoPoll: false});
            approval.renderBatchResult(b2, {autoPoll: false});
            return b1.concat(b2).map(x => x.requestId);
        });
        await openProcessing(page);
        const multiAfter = await page.evaluate(() => approval.tracked().map(x => x.requestId));
        const multiMissing = multiExpected.filter(id => !multiAfter.includes(id)).length;
        report.multiBatchAccumulation = {batch1: 65, batch2: 55, expected: 120, afterReload: multiAfter.length, missing: multiMissing};
        assert.equal(multiAfter.length, 120);
        assert.equal(multiMissing, 0);

        // 3. Network response drop across ALL 4 request payload shapes (JSON batch, FormData, URL-encoded form string, plain object).
        report.networkDrops = {};
        postAttempts = 0;

        // 3a. JSON batch (5 items) aborted -> all 5 preserved as UNKNOWN, no auto-POST.
        await openProcessing(page);
        const batchDropIds = await page.evaluate(() => {
            sessionStorage.clear();
            window.__dropDone = false;
            window.__dropErr = false;
            $.modal.alertError = () => { window.__dropErr = true; };
            const payload = Array.from({length: 5}, (_, i) => ({appId: 300 + i, version: 1, taskId: "t" + i, requestId: crypto.randomUUID()}));
            approval.submit("processAll", payload, () => { window.__dropDone = true; }, true);
            return payload.map(x => x.requestId);
        });
        await page.waitForFunction(() => window.__dropErr === true, null, {timeout: 10000});
        assert.equal(await page.evaluate(() => window.__dropDone), false, "Must never call done() on aborted batch");
        await openProcessing(page);
        const batchDropAfter = await page.evaluate(() => approval.tracked());
        assert.equal(batchDropAfter.length, 5);
        assert(batchDropAfter.every(x => x.state === "UNKNOWN" && batchDropIds.includes(x.requestId)));
        report.networkDrops.jsonBatch = {sent: 5, afterReload: batchDropAfter.length, allUnknown: true, posts: postAttempts};
        assert.equal(postAttempts, 1, "Aborted JSON batch must never auto-retry");

        // 3b. FormData aborted -> requestId preserved as UNKNOWN, sensitive form text NOT stored.
        postAttempts = 0;
        await openProcessing(page);
        const fdReqId = await page.evaluate(() => {
            sessionStorage.clear();
            window.__dropDone = false;
            window.__dropErr = false;
            $.modal.alertError = () => { window.__dropErr = true; };
            const rid = crypto.randomUUID();
            const fd = new FormData();
            fd.append("requestId", rid);
            fd.append("bizId", "1");
            fd.append("secretAnswer", "SENSITIVE_FORM_BODY_DO_NOT_STORE");
            approval.submit("probeForm", fd, () => { window.__dropDone = true; }, false);
            return rid;
        });
        await page.waitForFunction(() => window.__dropErr === true, null, {timeout: 10000});
        assert.equal(await page.evaluate(() => window.__dropDone), false);
        await openProcessing(page);
        const fdCheck = await page.evaluate(() => ({
            tracked: approval.tracked(),
            rawStorage: JSON.stringify(sessionStorage),
        }));
        assert.equal(fdCheck.tracked.length, 1);
        assert.equal(fdCheck.tracked[0].requestId, fdReqId);
        assert.equal(fdCheck.tracked[0].state, "UNKNOWN");
        assert(!fdCheck.rawStorage.includes("SENSITIVE_FORM_BODY_DO_NOT_STORE"), "Form data must never be persisted");
        assert.equal(postAttempts, 1, "Aborted FormData must never auto-retry");
        report.networkDrops.formData = {afterReload: 1, state: fdCheck.tracked[0].state, sensitiveLeaked: false, posts: postAttempts};

        // 3c. Serialized review form string (detailview.html) aborted -> requestId & appId preserved, comment NOT stored.
        postAttempts = 0;
        await openProcessing(page);
        const strReqId = await page.evaluate(() => {
            sessionStorage.clear();
            window.__dropDone = false;
            window.__dropErr = false;
            $.modal.alertError = () => { window.__dropErr = true; };
            const rid = crypto.randomUUID();
            const body = "3=" + encodeURIComponent("SENSITIVE_COMMENT_XYZ") + "&version=2&taskId=tk-77&requestId=" + encodeURIComponent(rid);
            approval.submit("submit-check-form/77/1/2", body, () => { window.__dropDone = true; }, false);
            return rid;
        });
        await page.waitForFunction(() => window.__dropErr === true, null, {timeout: 10000});
        assert.equal(await page.evaluate(() => window.__dropDone), false);
        await openProcessing(page);
        const strCheck = await page.evaluate(() => ({tracked: approval.tracked(), rawStorage: JSON.stringify(sessionStorage)}));
        assert.equal(strCheck.tracked.length, 1);
        assert.equal(strCheck.tracked[0].requestId, strReqId);
        assert.equal(strCheck.tracked[0].appId, 77);
        assert.equal(strCheck.tracked[0].state, "UNKNOWN");
        assert(!strCheck.rawStorage.includes("SENSITIVE_COMMENT_XYZ"));
        assert.equal(postAttempts, 1);
        report.networkDrops.serializedForm = {afterReload: 1, appId: 77, state: "UNKNOWN", sensitiveLeaked: false, posts: postAttempts};

        // 3d. Plain object aborted -> requestId preserved as UNKNOWN.
        postAttempts = 0;
        await openProcessing(page);
        const plainReqId = await page.evaluate(() => {
            sessionStorage.clear();
            window.__dropErr = false;
            $.modal.alertError = () => { window.__dropErr = true; };
            const rid = crypto.randomUUID();
            approval.submit("claim/88", {appId: 88, version: 1, taskId: "tk-88", requestId: rid}, () => {}, false);
            return rid;
        });
        await page.waitForFunction(() => window.__dropErr === true, null, {timeout: 10000});
        await openProcessing(page);
        const plainAfter = await page.evaluate(() => approval.tracked());
        assert.equal(plainAfter.length, 1);
        assert.equal(plainAfter[0].requestId, plainReqId);
        assert.equal(plainAfter[0].state, "UNKNOWN");
        assert.equal(postAttempts, 1);
        report.networkDrops.plainObject = {afterReload: 1, appId: 88, state: "UNKNOWN", posts: postAttempts};

        // 4. Query interruption, not-found, and DONE cleanup after reload (0 POSTs).
        postAttempts = 0;
        recoveryMode = "abort";
        await page.evaluate(id => new Promise(res => approval.queryStatus(id, () => res())), plainReqId);
        let stAfterAbort = await page.evaluate(() => approval.tracked()[0]);
        assert.equal(stAfterAbort.state, "UNKNOWN");

        recoveryMode = "notfound";
        await page.evaluate(id => new Promise(res => approval.queryStatus(id, () => res())), plainReqId);
        let stAfterNotFound = await page.evaluate(() => approval.tracked()[0]);
        assert.equal(stAfterNotFound.state, "UNKNOWN");

        recoveryMode = "done";
        await page.evaluate(id => new Promise(res => approval.queryStatus(id, () => res())), plainReqId);
        assert.equal(await page.evaluate(() => approval.tracked().length), 0);
        await openProcessing(page);
        assert.equal(await page.evaluate(() => approval.tracked().length), 0);
        assert.equal(postAttempts, 0);
        report.queryTransitions = {afterAbort: stAfterAbort.state, afterNotFound: stAfterNotFound.state, afterDoneReloadCount: 0, posts: postAttempts};

        // 5. Poll limit reached -> stays PENDING with clear limit message, stops polling, 0 POSTs.
        postAttempts = 0;
        recoveryMode = "retry";
        recoveryHits = 0;
        await page.clock.install();
        await openProcessing(page);
        const pollId = await page.evaluate(() => {
            sessionStorage.clear();
            const rid = crypto.randomUUID();
            approval.renderBatchResult([{requestId: rid, appId: 501, state: "PENDING", message: "对账中"}], {autoPoll: true, maxPolls: 3});
            return rid;
        });
        for (let tick = 0; tick < 5; tick++) {
            await page.clock.fastForward(1600);
            await page.waitForTimeout(50);
        }
        const pollState = await page.evaluate(id => {
            const tr = document.querySelector(`#approval-batch-panel tr[data-request-id="${id}"]`);
            return {
                rowState: tr ? tr.getAttribute("data-state") : null,
                rowMsg: tr ? tr.querySelector(".batch-item-msg").textContent : "",
                tracked: approval.tracked(),
            };
        }, pollId);
        assert.equal(recoveryHits, 3, `Expected exactly 3 polls up to maxPolls=3, got ${recoveryHits}`);
        assert.equal(pollState.rowState, "PENDING");
        assert(pollState.rowMsg.includes("上限"), pollState.rowMsg);
        assert.equal(pollState.tracked.length, 1);
        assert.equal(pollState.tracked[0].state, "PENDING");
        assert.equal(postAttempts, 0);
        report.pollLimit = {maxPolls: 3, actualPolls: recoveryHits, finalState: pollState.rowState, msg: pollState.rowMsg, posts: postAttempts};

        // Uninstall clock cleanly by opening a fresh page for per-user isolation & storage failure tests.
        const page2 = await browser.newPage();
        await page2.route("**/*", r => r.request().url().startsWith(base) ? r.continue() : r.abort());

        // 6. Per-user isolation in the SAME browser tab (same sessionStorage!).
        await loginAs(page2, "reviewer");
        await openProcessing(page2);
        const u1Ids = await page2.evaluate(() => {
            sessionStorage.clear();
            const items = Array.from({length: 3}, (_, i) => ({requestId: crypto.randomUUID(), appId: 600 + i, state: "PENDING"}));
            approval.renderBatchResult(items, {autoPoll: false});
            return {actorId: window.BOCIT_ACTOR_ID, ids: items.map(x => x.requestId)};
        });
        assert.equal(u1Ids.actorId, 2);

        // Switch user to reviewer2 in the SAME tab without clearing sessionStorage!
        await loginAs(page2, "reviewer2");
        await openProcessing(page2);
        const u2Check = await page2.evaluate(() => ({
            actorId: window.BOCIT_ACTOR_ID,
            trackedBefore: approval.tracked().length,
            panelVisible: document.querySelectorAll("#approval-tracked-panel").length,
        }));
        assert.equal(u2Check.actorId, 43);
        assert.equal(u2Check.trackedBefore, 0, "User B must NOT see User A's tracked operations");
        assert.equal(u2Check.panelVisible, 0);

        const u2Id = await page2.evaluate(() => {
            const id = crypto.randomUUID();
            approval.renderBatchResult([{requestId: id, appId: 700, state: "MANUAL"}], {autoPoll: false});
            return id;
        });

        // Switch back to reviewer in the SAME tab -> must see ONLY reviewer's 3 items!
        await loginAs(page2, "reviewer");
        await openProcessing(page2);
        const u1Back = await page2.evaluate(() => approval.tracked().map(x => x.requestId));
        assert.equal(u1Back.length, 3);
        assert(u1Ids.ids.every(id => u1Back.includes(id)));
        assert(!u1Back.includes(u2Id), "User A must NOT see User B's tracked operations");
        report.userIsolation = {
            reviewerActorId: 2,
            reviewer2ActorId: 43,
            reviewer2SawReviewerItems: u2Check.trackedBefore,
            reviewerRestoredOwnItems: u1Back.length,
            crossUserLeak: 0,
        };

        // 7. Storage failure fallback (QuotaExceededError) -> in-memory preserved + warning & export box with all IDs.
        await openProcessing(page2);
        const storageFail = await page2.evaluate(() => {
            sessionStorage.clear();
            const origSet = Storage.prototype.setItem;
            Storage.prototype.setItem = function () {
                throw new DOMException("QuotaExceededError", "QuotaExceededError");
            };
            try {
                const items = Array.from({length: 25}, (_, i) => ({requestId: crypto.randomUUID(), appId: 800 + i, state: "PENDING"}));
                approval.renderBatchResult(items, {autoPoll: false});
                const warn = document.getElementById("approval-storage-warning");
                const box = document.getElementById("approval-export-ids");
                const exportText = box ? box.value : "";
                const missingInExport = items.filter(it => !exportText.includes(it.requestId)).length;
                return {
                    inMemoryCount: approval.tracked().length,
                    warningVisible: Boolean(warn),
                    missingInExport,
                    exportLines: exportText.trim().split("\n").length,
                };
            } finally {
                Storage.prototype.setItem = origSet;
            }
        });
        assert.equal(storageFail.inMemoryCount, 25);
        assert.equal(storageFail.warningVisible, true);
        assert.equal(storageFail.missingInExport, 0);
        assert.equal(storageFail.exportLines, 25);
        report.storageFailureFallback = storageFail;

        console.log(JSON.stringify(report, null, 2));
    } finally {
        await browser.close();
    }
}

(async () => {
    if (mode === "real-batch") {
        await runRealBatch21(JSON.parse(process.argv[3]));
    } else if (mode === "real-cleanup") {
        await runRealBatchCleanup(JSON.parse(process.argv[3]));
    } else if (mode === "edge-suite") {
        await runEdgeSuite();
    } else {
        throw new Error("Usage: node verify_b1_rework_ui.js <real-batch|real-cleanup|edge-suite> [json]");
    }
})().catch(err => {
    console.error(err.stack || err.message);
    process.exitCode = 1;
});
