// Run with Playwright and Chrome installed: node src/test/js/dashboard-browser.cjs
const {chromium} = require("playwright");
const assert = require("node:assert/strict");
const path = require("node:path");

async function checkLayout(page) {
    await page.evaluate(async () => {
        await document.fonts.ready;
        const rect = selector => document.querySelector(selector).getBoundingClientRect();
        const dashboard = getComputedStyle(document.querySelector("#dashboard"));
        if (dashboard.paddingBottom !== dashboard.paddingLeft || dashboard.paddingRight !== dashboard.paddingLeft)
            throw Error("Unequal gutters");
        if (rect("#section3").bottom !== rect("#section2").bottom || rect("#section3").top !== rect("#section1").top)
            throw Error("Misaligned columns");
        if (document.documentElement.scrollHeight > innerHeight || document.documentElement.scrollWidth > innerWidth)
            throw Error("Page overflow at " + innerWidth + "x" + innerHeight);
        for (const el of document.querySelectorAll("#dashboard button, #duration, .seat-editor input, .history-track, .interval-tip:not([hidden])")) {
            if (!el.getClientRects().length || el.inert) continue;
            const box = el.getBoundingClientRect();
            if (box.left < 0 || box.top < 0 || box.bottom > innerHeight || box.right > innerWidth)
                throw Error("Outside viewport: " + el.outerHTML);
        }
    });
}

async function run(browser) {
    const page = await browser.newPage({hasTouch:true, timezoneId:"Europe/Vienna"});
    page.setDefaultTimeout(5000);
    const errors = [];
    page.on("pageerror", error => errors.push(error.message));
    await page.route("http://localhost/**", route => {
        const url = new URL(route.request().url());
        if (url.pathname === "/api/dashboard/duration") return route.fulfill({json:35});
        if (url.pathname === "/api/dashboard/sensor-history") {
            const date = url.searchParams.get("date");
            const start = Date.parse(date + "T00:00:00Z");
            const seats = [1,2,3,4,5].map(id => ({id, name:"Koje " + id, intervals:[
                {state:"ONLINE", start, end:start + 18000000},
                {state:"STALE", start:start + 18000000, end:start + 18001000},
                {state:"OFFLINE", start:start + 18001000, end:start + 36000000}
            ]}));
            return route.fulfill({json:{date, start, zone:"UTC", asOf:new Date(start + 36000000).toISOString(),
                nextMidnight:new Date(start + 86400000).toISOString(), seats}});
        }
        const folder = url.pathname.includes("fixture") ? "test" : "main";
        return route.fulfill({path:path.join(__dirname, "../..", folder, "resources/META-INF/resources", url.pathname)});
    });
    await page.addInitScript(() => {
        sessionStorage.loggedIn = "true";
        window.WebSocket = class { constructor() { window.socket = this; } };
    });
    await page.goto("http://localhost/dashboard.html");
    await page.waitForSelector(".history-track");
    await page.evaluate(() => socket.onmessage({data:JSON.stringify([1,2,3,4,5].map(id =>
        ({id, name:"Koje " + id, sensorHealthState:"UNKNOWN"})))}));
    assert.equal(await page.locator("#history-rows select").count(), 0);
    assert.equal(await page.locator(".history-track").count(), 5);
    const track = page.locator(".history-track").first();
    for (const [width,height] of [[1366,768],[1280,720],[1280,600]]) {
        await page.setViewportSize({width,height});
        await checkLayout(page);
        await page.locator(".seat").first().press("Enter");
        await checkLayout(page);
        await page.locator(".seat-editor button[type=button]").click();
        await track.locator("[data-state=ONLINE]").tap();
        await track.press("ArrowRight");
        assert.match(await track.getAttribute("aria-valuetext"), /Verzögert/);
        await checkLayout(page);
        const oldTrack = await track.elementHandle();
        await page.evaluate(() => availability.connection(true));
        await page.waitForFunction(old => !old.isConnected, oldTrack);
        await page.waitForFunction(() => document.activeElement?.dataset.start &&
            document.activeElement.getAttribute("aria-valuetext").includes("Verzögert"));
        await track.press("Escape");
        assert(await track.locator(".interval-tip").isHidden());
    }
    await page.goto("http://localhost/dashboard-layout-fixture.html");
    for (const width of [320,390]) {
        await page.setViewportSize({width,height:700});
        const tracks = page.locator(".history-track");
        assert.equal(await tracks.count(), 30);
        await tracks.last().locator("[data-state]").tap();
        const box = await tracks.last().locator(".interval-tip").boundingBox();
        assert(box && box.x >= 0 && box.x + box.width <= width && box.y >= 0 && box.y + box.height <= 700);
        assert(await page.evaluate(() => scrollY > 0 && document.documentElement.scrollWidth === innerWidth));
    }
    assert.deepEqual(errors, []);
}

(async () => {
    const browser = await chromium.launch({channel:"chrome"});
    try { await run(browser); }
    finally { await browser.close(); }
})();
