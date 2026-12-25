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

        // 8. B1-R4: Degraded storage with pre-existing persisted record -> update, DONE deletion,
        //    per-user isolation while degraded, recovery sync, reload, and empty-clear while degraded.
        await loginAs(page2, "reviewer");
        await openProcessing(page2);
        const quotaLifecycle = await page2.evaluate(() => {
            const a = crypto.randomUUID(), b = crypto.randomUUID();
            const key = "bocit.approval.tracked.v2.u" + window.BOCIT_ACTOR_ID;
            const snap = () => ({
                tracked: approval.tracked().map(x => [x.appId, x.state]),
                warning: Boolean(document.querySelector("#approval-storage-warning")),
                exported: (document.querySelector("#approval-export-ids")?.value || "").trim().split("\n").filter(Boolean).map(s => s.split("\t")[0]),
            });
            const out = {};
            sessionStorage.clear();
            approval.renderBatchResult([{requestId: a, appId: 8001, state: "PENDING"}], {autoPoll: false});
            out.before = snap();

            const origSet = Storage.prototype.setItem;
            Storage.prototype.setItem = function (k, v) {
                if (k === key) throw new DOMException("quota", "QuotaExceededError");
                return origSet.call(this, k, v);
            };
            try {
                approval.renderBatchResult([{requestId: b, appId: 8002, state: "MANUAL"}], {autoPoll: false});
                out.onQuotaAdd = snap();
                approval.renderBatchResult([{requestId: b, appId: 8002, state: "UNKNOWN"}], {autoPoll: false});
                out.onQuotaUpdate = snap();
                approval.renderBatchResult([{requestId: a, appId: 8001, state: "DONE"}], {autoPoll: false});
                out.afterDoneUnderQuota = snap();
            } finally {
                Storage.prototype.setItem = origSet;
            }
            approval.renderBatchResult([{requestId: b, appId: 8002, state: "MANUAL"}], {autoPoll: false});
            out.afterStorageRecovered = snap();
            out.ids = {a, b};
            return out;
        });
        assert.deepEqual(quotaLifecycle.before.tracked, [[8001, "PENDING"]]);
        assert.equal(quotaLifecycle.onQuotaAdd.warning, true);
        assert.equal(quotaLifecycle.onQuotaAdd.tracked.length, 2);
        assert.deepEqual(quotaLifecycle.onQuotaUpdate.tracked, [[8002, "UNKNOWN"], [8001, "PENDING"]]);
        assert.equal(quotaLifecycle.afterDoneUnderQuota.warning, true);
        assert.deepEqual(quotaLifecycle.afterDoneUnderQuota.tracked, [[8002, "UNKNOWN"]], "B1-R4: DONE must not be revived by stale persisted storage");
        assert.deepEqual(quotaLifecycle.afterDoneUnderQuota.exported, ["#8002"]);
        assert.equal(quotaLifecycle.afterStorageRecovered.warning, false);
        assert.deepEqual(quotaLifecycle.afterStorageRecovered.tracked, [[8002, "MANUAL"]]);

        await page2.reload();
        await page2.waitForFunction(() => typeof window.approval === "object", null, {timeout: 15000});
        const afterQuotaReload = await page2.evaluate(() => approval.tracked().map(x => [x.appId, x.state]));
        assert.deepEqual(afterQuotaReload, [[8002, "MANUAL"]], "B1-R4: reload after recovery must not revive #8001");

        // Also clear last remaining item (#8002 -> DONE) while setItem throws QuotaExceededError.
        const afterClearUnderQuota = await page2.evaluate(bId => {
            const key = "bocit.approval.tracked.v2.u" + window.BOCIT_ACTOR_ID;
            const origSet = Storage.prototype.setItem;
            Storage.prototype.setItem = function (k, v) {
                if (k === key) throw new DOMException("quota", "QuotaExceededError");
                return origSet.call(this, k, v);
            };
            try {
                approval.renderBatchResult([{requestId: bId, appId: 8002, state: "DONE"}], {autoPoll: false});
                return {tracked: approval.tracked().length, panel: document.querySelectorAll("#approval-tracked-panel").length};
            } finally {
                Storage.prototype.setItem = origSet;
            }
        }, quotaLifecycle.ids.b);
        assert.equal(afterClearUnderQuota.tracked, 0);
        assert.equal(afterClearUnderQuota.panel, 0);
        await page2.reload();
        await page2.waitForFunction(() => typeof window.approval === "object", null, {timeout: 15000});
        assert.equal(await page2.evaluate(() => approval.tracked().length), 0);
        quotaLifecycle.afterReload = afterQuotaReload;
        quotaLifecycle.afterClearUnderQuota = afterClearUnderQuota;
        report.quotaDegradedLifecycle = quotaLifecycle;

        // 9. B1-R3b & B1-R3c: Out-of-order GET responses (late error after DONE, late RETRY after MANUAL,
        //    and independence between two distinct requestIds in the same batch).
        const page3 = await browser.newPage();
        let reqAId = "", reqBId = "";
        let releaseAFail, releaseBManual, gotAFail, gotBManual;
        const holdAFail = new Promise(r => releaseAFail = r), readyAFail = new Promise(r => gotAFail = r);
        const holdBManual = new Promise(r => releaseBManual = r), readyBManual = new Promise(r => gotBManual = r);
        const aHits = {count: 0};
        const bHits = {count: 0};
        await page3.route("**/*", async route => {
            const u = route.request().url();
            if (!u.startsWith(base)) return route.abort();
            if (reqAId && u.includes("/recovery/" + reqAId)) {
                aHits.count++;
                if (aHits.count === 1) {
                    gotAFail();
                    await holdAFail;
                    return route.abort(); // Late network failure arriving AFTER manual DONE
                }
                return route.fulfill({status: 200, contentType: "application/json", body: JSON.stringify({code: 0, data: {request_id: reqAId, app_id: 9001, state: "DONE"}})});
            }
            if (reqBId && u.includes("/recovery/" + reqBId)) {
                bHits.count++;
                if (bHits.count === 1) {
                    gotBManual();
                    await holdBManual;
                    return route.fulfill({status: 200, contentType: "application/json", body: JSON.stringify({code: 0, data: {request_id: reqBId, app_id: 9002, state: "RETRY"}})});
                }
                return route.fulfill({status: 200, contentType: "application/json", body: JSON.stringify({code: 0, data: {request_id: reqBId, app_id: 9002, state: "MANUAL"}})});
            }
            return route.continue();
        });
        await loginAs(page3, "reviewer");
        await openProcessing(page3);
        const pairIds = await page3.evaluate(() => {
            sessionStorage.clear();
            const a = crypto.randomUUID(), b = crypto.randomUUID();
            return {a, b};
        });
        reqAId = pairIds.a;
        reqBId = pairIds.b;
        await page3.evaluate(({a, b}) => {
            approval.renderBatchResult([
                {requestId: a, appId: 9001, state: "PENDING", message: "对账中"},
                {requestId: b, appId: 9002, state: "PENDING", message: "对账中"},
            ], {autoPoll: false});
            // Fire slow first query for A and B (both held).
            approval.queryBatchItem(a);
            approval.queryBatchItem(b);
        }, pairIds);
        await Promise.all([readyAFail, readyBManual]);
        // Fire newer manual queries: A -> DONE, B -> MANUAL.
        await page3.evaluate(({a, b}) => {
            approval.queryBatchItem(a);
            approval.queryBatchItem(b);
        }, pairIds);
        await page3.waitForFunction(({a, b}) => {
            const ra = document.querySelector(`#approval-batch-panel tr[data-request-id="${a}"]`);
            const rb = document.querySelector(`#approval-batch-panel tr[data-request-id="${b}"]`);
            return ra && ra.getAttribute("data-state") === "DONE" && rb && rb.getAttribute("data-state") === "MANUAL";
        }, pairIds, {timeout: 10000});

        // Now release delayed query #1 for A (network abort) and B (stale RETRY).
        releaseAFail();
        releaseBManual();
        await page3.waitForTimeout(300);

        const raceSnap = await page3.evaluate(({a, b}) => ({
            aRow: document.querySelector(`#approval-batch-panel tr[data-request-id="${a}"]`)?.getAttribute("data-state"),
            bRow: document.querySelector(`#approval-batch-panel tr[data-request-id="${b}"]`)?.getAttribute("data-state"),
            tracked: approval.tracked().map(x => [x.appId, x.state]),
        }), pairIds);
        await page3.reload();
        await page3.waitForFunction(() => typeof window.approval === "object", null, {timeout: 15000});
        const raceReload = await page3.evaluate(() => approval.tracked().map(x => [x.appId, x.state]));
        assert.equal(raceSnap.aRow, "DONE", "Late failed GET must not downgrade settled DONE batch row");
        assert.equal(raceSnap.bRow, "MANUAL", "Late RETRY GET must not overwrite newer MANUAL batch row");
        assert.deepEqual(raceSnap.tracked, [[9002, "MANUAL"]], "A must stay cleared while B stays MANUAL");
        assert.deepEqual(raceReload, [[9002, "MANUAL"]], "Reload must keep only B as MANUAL");
        report.outOfOrderQueryGuards = {raceSnap, raceReload, aHits: aHits.count, bHits: bHits.count};

        // 10. Coalesced table refresh on burst auto-DONE & zero refresh on stale callbacks.
        const page4 = await browser.newPage();
        await page4.route("**/*", route => {
            const u = route.request().url();
            if (!u.startsWith(base)) return route.abort();
            if (u.includes("/bdap/bdapApp/recovery/")) {
                const id = u.split("/recovery/")[1];
                return route.fulfill({status: 200, contentType: "application/json", body: JSON.stringify({code: 0, data: {request_id: id, app_id: 9501, state: "DONE"}})});
            }
            return route.continue();
        });
        await loginAs(page4, "reviewer");
        await openProcessing(page4);
        const burst = await page4.evaluate(async () => {
            sessionStorage.clear();
            let refreshes = 0;
            const origRefresh = $.table.refresh;
            $.table.refresh = function () { refreshes++; };
            try {
                const ids = [crypto.randomUUID(), crypto.randomUUID(), crypto.randomUUID()];
                approval.renderBatchResult(ids.map((id, i) => ({requestId: id, appId: 9501 + i, state: "PENDING"})), {autoPoll: false});
                // Trigger 3 completions within the 120ms debounce window -> should coalesce into 1 refresh.
                ids.forEach(id => approval.queryBatchItem(id));
                await new Promise(r => setTimeout(r, 350));
                const afterBurst = refreshes;
                // Re-querying already-settled DONE items must be treated as stale -> 0 extra refreshes.
                ids.forEach(id => approval.queryBatchItem(id));
                await new Promise(r => setTimeout(r, 250));
                return {afterBurst, afterDuplicateStale: refreshes, tracked: approval.tracked().length};
            } finally {
                $.table.refresh = origRefresh;
            }
        });
        assert.equal(burst.afterBurst, 1, "Burst of 3 rapid DONE completions should coalesce into 1 table refresh");
        assert.equal(burst.afterDuplicateStale, 1, "Stale/duplicate DONE callbacks must not trigger extra refreshes");
        assert.equal(burst.tracked, 0);
        report.coalescedTableRefresh = burst;

        console.log(JSON.stringify(report, null, 2));
    } finally {
        await browser.close();
    }
}

async function runRealAutoRefresh(item) {
    // Exact B1-R5 real-request verification: single POST -> 503(once) -> PENDING -> automatic poll -> DONE,
    // without any manual query click, verifying processing table auto-refreshes and removes the completed app.
    const browser = await chromium.launch({channel: "chrome", headless: true});
    try {
        const p = await browser.newPage();
        await loginAs(p, "reviewer");
        const log = {appId: item.appId, requestId: item.requestId, posts: 0, recoveryGets: 0, listRequests: 0};
        p.on("request", r => {
            if (r.method() === "POST" && r.url().includes("/processAll")) log.posts++;
            if (r.url().includes("/recovery/" + item.requestId)) log.recoveryGets++;
            if (r.url().includes("/listProcessing")) log.listRequests++;
        });
        await p.route("**/*", r => r.request().url().startsWith(base) ? r.continue() : r.abort());

        await openProcessing(p);
        await p.waitForFunction(id => $("#bootstrap-table").bootstrapTable("getData").some(r => r.id === id), item.appId, {timeout: 15000});
        const snap = () => p.evaluate(id => {
            const rows = $("#bootstrap-table").bootstrapTable("getData");
            const pos = rows.findIndex(x => x.id === id);
            const tr = document.querySelector('#bootstrap-table tbody tr[data-index="' + pos + '"]');
            return {
                inList: pos >= 0,
                canApprove: pos >= 0 && Boolean(rows[pos].params && rows[pos].params.canApprove),
                processVisible: Boolean(tr && tr.querySelector("a.process")),
                tracked: approval.tracked().map(x => x.state),
                batchState: document.querySelector("#approval-batch-panel tbody tr")?.dataset.state || null,
            };
        }, item.appId);

        log.before = await snap();
        log.beforeReads = log.listRequests;
        const postResp = p.waitForResponse(r => r.url().includes("/processAll") && r.request().method() === "POST", {timeout: 20000});
        await p.evaluate(x => {
            sessionStorage.clear();
            approval.submit("processAll", [x], () => {}, true);
        }, item);
        log.initial = (await (await postResp).json()).items[0].state;
        assert.equal(log.initial, "PENDING");

        // Wait for automatic polling alone (zero manual clicks) to reach DONE and refresh the table.
        await p.waitForFunction(() => document.querySelector("#approval-batch-panel tbody tr")?.dataset.state === "DONE", null, {timeout: 25000});
        await p.waitForFunction(id => !$("#bootstrap-table").bootstrapTable("getData").some(r => r.id === id), item.appId, {timeout: 8000});
        await p.waitForTimeout(500);
        log.afterAutoDone = await snap();
        log.readsAfter = log.listRequests;

        const apiResp = await p.request.post(base + "bdap/bdapApp/listProcessing", {form: {pageNum: 1, pageSize: 50}});
        const apiData = await apiResp.json();
        assert.equal(apiData.code, 0);
        log.apiContains = apiData.rows.some(x => x.id === item.appId);

        console.log(JSON.stringify(log));
        assert.equal(log.posts, 1);
        assert.equal(log.before.inList, true);
        assert.equal(log.afterAutoDone.batchState, "DONE");
        assert.deepEqual(log.afterAutoDone.tracked, []);
        assert.equal(log.afterAutoDone.inList, false, "Completed app must disappear from processing table automatically");
        assert.equal(log.afterAutoDone.processVisible, false);
        assert.equal(log.apiContains, false);
        assert(log.readsAfter > log.beforeReads, "Processing table must auto-refresh after automatic DONE");
    } finally {
        await browser.close();
    }
}

function runQuerySeqBounds() {
    // White-box Node VM verification of querySeq / inFlightQueryCount / settledDoneMap lifecycle:
    // 1. 500/1000/1500 completed IDs -> sequences=0, inFlight=0, doneCache<=500, timers=0.
    // 2. While an older GET is still in flight and a newer GET finishes, querySeq stays alive until the older GET completes,
    //    rejecting the older GET as stale and then recycling querySeq to 0 without affecting sibling IDs.
    const fs = require("fs");
    const vm = require("vm");
    const {randomUUID} = require("crypto");
    const src = fs.readFileSync("bocit-bdap/src/main/resources/static/js/approval.js", "utf8");
    const marker = "operation: operation,";
    const instrumented = src.replace(
        marker,
        marker + " _probe: function(){return {sequences:Object.keys(querySeq).length, inFlight:Object.keys(inFlightQueryCount).length, doneCache:Object.keys(settledDoneMap).length, timers:Object.keys(pollTimers).length};},"
    );
    const pendingCallbacks = [];
    let mode = "sync-done";
    let calls = 0;
    const $ = () => ({remove() {}});
    $.getJSON = (url) => {
        const entry = {url, doneCb: null, failCb: null};
        const api = {
            done(fn) {
                entry.doneCb = fn;
                if (mode === "sync-done") {
                    calls++;
                    fn({code: 0, data: {state: "DONE", app_id: calls}});
                } else {
                    pendingCallbacks.push(entry);
                }
                return api;
            },
            fail(fn) {
                entry.failCb = fn;
                return api;
            }
        };
        return api;
    };
    const ctxObj = {
        ctx: "/it/",
        window: {BOCIT_ACTOR_ID: 2, sessionStorage: {getItem: () => null, removeItem: () => {}, setItem: () => {}}},
        $, clearTimeout, setTimeout
    };
    vm.runInNewContext(instrumented, ctxObj);
    const a = ctxObj.approval;

    const checkpoints = [];
    for (let i = 1; i <= 1500; i++) {
        a.queryStatus(randomUUID(), () => {});
        if (i % 500 === 0) {
            const snap = {completed: i, tracked: a.tracked().length, ...a._probe()};
            checkpoints.push(snap);
            assert.equal(snap.tracked, 0);
            assert.equal(snap.sequences, 0);
            assert.equal(snap.inFlight, 0);
            assert(snap.doneCache <= 500);
            assert.equal(snap.timers, 0);
        }
    }

    // Verify in-flight sequence preservation during concurrent overlapping GETs + sibling independence.
    mode = "manual";
    const idA = randomUUID(), idB = randomUUID();
    const resA = [], resB = [];
    a.queryStatus(idA, r => resA.push(r)); // pendingCallbacks[0] (seq 1 for A)
    a.queryStatus(idB, r => resB.push(r)); // pendingCallbacks[1] (seq 1 for B)
    a.queryStatus(idA, r => resA.push(r)); // pendingCallbacks[2] (seq 2 for A)
    const whileInFlight = a._probe();
    assert.equal(whileInFlight.sequences, 2);
    assert.equal(whileInFlight.inFlight, 2);

    // Finish newer seq 2 for A as MANUAL -> seq 1 for A is STILL in flight, so querySeq[A] must remain!
    pendingCallbacks[2].doneCb({code: 0, data: {state: "MANUAL", app_id: 7001}});
    const afterANewer = a._probe();
    assert.equal(afterANewer.sequences, 2, "querySeq for A must stay alive while older seq 1 GET is still in flight");
    assert.equal(afterANewer.inFlight, 2);

    // Finish older seq 1 for A as RETRY -> MUST be dropped as stale, and now querySeq[A] recycles!
    pendingCallbacks[0].doneCb({code: 0, data: {state: "RETRY", app_id: 7001}});
    const afterAOlder = a._probe();
    assert.equal(resA[0].state, "MANUAL");
    assert.equal(resA[0].stale, false);
    assert.equal(resA[1].stale, true, "Older seq 1 GET must be rejected as stale");
    assert.equal(afterAOlder.sequences, 1, "Only sibling B should remain in querySeq");
    assert.equal(afterAOlder.inFlight, 1);

    // Finish sibling B as DONE -> all sequences and in-flight counters recycle to 0!
    pendingCallbacks[1].doneCb({code: 0, data: {state: "DONE", app_id: 7002}});
    const afterB = a._probe();
    assert.equal(resB[0].state, "DONE");
    assert.equal(resB[0].newlySettled, true);
    assert.equal(afterB.sequences, 0);
    assert.equal(afterB.inFlight, 0);

    console.log(JSON.stringify({checkpoints, whileInFlight, afterANewer, afterAOlder, afterB}, null, 2));
}

async function runRealLateGet(item) {
    // Exact B1-R3 real-request reproduction: hold first real RETRY GET, wait for server DONE,
    // click manual query (DONE), release delayed RETRY GET, verify no revival before & after reload.
    const browser = await chromium.launch({channel: "chrome", headless: true});
    try {
        const p = await browser.newPage();
        await loginAs(p, "reviewer");
        const statusURL = base + "bdap/bdapApp/recovery/" + item.requestId;
        const log = {appId: item.appId, requestId: item.requestId, posts: 0, getStates: []};
        let releaseOld, gotOld;
        const hold = new Promise(r => releaseOld = r);
        const ready = new Promise(r => gotOld = r);
        p.on("request", r => {
            if (r.method() === "POST" && r.url().includes("/processAll")) log.posts++;
        });
        await p.route("**/*", async r => {
            const url = r.request().url();
            if (!url.startsWith(base)) return r.abort();
            if (!url.startsWith(statusURL)) return r.continue();
            const resp = await r.fetch();
            const state = (await resp.json()).data.state;
            log.getStates.push(state);
            if (log.getStates.length === 1) {
                gotOld();
                await hold;
            }
            return r.fulfill({response: resp});
        });

        await openProcessing(p);
        const snap = () => p.evaluate(() => ({
            display: document.querySelector("#approval-batch-panel tbody tr")?.dataset.state || null,
            tracked: approval.tracked().map(i => ({appId: i.appId, requestId: i.requestId, state: i.state})),
        }));
        const postResp = p.waitForResponse(r => r.url().includes("/processAll") && r.request().method() === "POST", {timeout: 20000});
        await p.evaluate(x => {
            sessionStorage.clear();
            approval.submit("processAll", [x], () => {}, true);
        }, item);
        log.initial = (await (await postResp).json()).items[0].state;
        assert.equal(log.initial, "PENDING");

        await Promise.race([ready, p.waitForTimeout(10000).then(() => { throw new Error("No first auto-poll GET arrived"); })]);
        assert(["RUNNING", "RETRY", "PENDING"].includes(log.getStates[0]), JSON.stringify(log));

        // Wait for real background compensation to reach DONE on server.
        for (let i = 0; i < 80; i++) {
            const st = (await (await p.request.get(statusURL)).json()).data.state;
            if (st === "DONE") break;
            await p.waitForTimeout(150);
        }

        // Click manual query button -> resolves DONE immediately (not stuck behind held first GET!).
        await p.locator("#approval-batch-panel .batch-item-query").click();
        await p.waitForFunction(() => document.querySelector("#approval-batch-panel tbody tr")?.dataset.state === "DONE", null, {timeout: 10000});
        log.afterManual = await snap();

        // Release delayed first RETRY response and wait for it to settle + verify no extra poll fires.
        const getCountBeforeRelease = log.getStates.length;
        const delivered = p.waitForResponse(r => r.url().startsWith(statusURL), {timeout: 10000});
        releaseOld();
        await delivered;
        await p.waitForTimeout(2000); // > 1500ms poll interval to confirm no poll timer was resurrected
        log.afterDelayedGet = await snap();
        log.extraGetsAfterRelease = log.getStates.length - getCountBeforeRelease;

        await p.reload();
        await p.waitForFunction(() => typeof window.approval === "object", null, {timeout: 15000});
        log.afterReload = await snap();
        log.server = (await (await p.request.get(statusURL)).json()).data.state;

        console.log(JSON.stringify(log));
        assert.equal(log.posts, 1);
        assert.equal(log.server, "DONE");
        assert.equal(log.afterManual.display, "DONE");
        assert.deepEqual(log.afterManual.tracked, []);
        assert.equal(log.afterDelayedGet.display, "DONE");
        assert.deepEqual(log.afterDelayedGet.tracked, [], "B1-R3: delayed RETRY response must not revive DONE item");
        assert.equal(log.extraGetsAfterRelease, 0, "B1-R3: delayed RETRY must not reschedule auto-polling");
        assert.deepEqual(log.afterReload.tracked, [], "B1-R3: reload must not show already-confirmed DONE item");
    } finally {
        await browser.close();
    }
}

(async () => {
    if (mode === "real-batch") {
        await runRealBatch21(JSON.parse(process.argv[3]));
    } else if (mode === "real-cleanup") {
        await runRealBatchCleanup(JSON.parse(process.argv[3]));
    } else if (mode === "real-late-get") {
        await runRealLateGet(JSON.parse(process.argv[3]));
    } else if (mode === "real-auto-refresh") {
        await runRealAutoRefresh(JSON.parse(process.argv[3]));
    } else if (mode === "query-seq-bounds") {
        runQuerySeqBounds();
    } else if (mode === "edge-suite") {
        await runEdgeSuite();
    } else {
        throw new Error("Usage: node verify_b1_rework_ui.js <real-batch|real-cleanup|real-late-get|real-auto-refresh|query-seq-bounds|edge-suite> [json]");
    }
})().catch(err => {
    console.error(err.stack || err.message);
    process.exitCode = 1;
});
