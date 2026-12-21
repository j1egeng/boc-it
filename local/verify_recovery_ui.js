// Called by verify_recovery.py --ui against a new, already claimed demo application.
const {chromium} = require("playwright-core");
const assert = require("assert").strict;
const [id, key, taskId, version] = process.argv.slice(2);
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
        let writes = 0, reads = 0;
        page.on("request", req => {
            if (req.url().includes("/submit-check-form/")) writes++;
            if (req.url().endsWith("/recovery/" + key)) reads++;
        });
        await page.goto(base + "bdap/bdapApp/detail/" + id);
        await page.locator("#accept").waitFor({state: "visible", timeout: 8000});
        await page.evaluate(({id,key,taskId,version}) => {
            approval.submit("submit-check-form/" + id + "/1/2",
                {requestId:key, taskId, version, 3:"同意"}, result => { window.recovered = result; });
        }, {id,key,taskId,version});
        await page.waitForFunction(() => window.recovered, null, {timeout: 20000});
        const response = await page.evaluate(() => window.recovered);
        assert.equal(response.code, 0);
        assert.equal(response.data, Number(id));
        assert.equal(writes, 1);
        assert(reads > 0);
        console.log("PASS browser completion callback, POSTs", writes, "status reads", reads);
    } finally {
        await browser.close();
    }
})().catch(err => {console.error(err.message); process.exitCode = 1;});
