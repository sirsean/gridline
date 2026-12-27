const { chromium } = require(process.env.GRIDLINE_PLAYWRIGHT || 'playwright');
const path = require('path');
const assert = require('assert/strict');

(async () => {
  const browser = await chromium.launch({
    executablePath: process.env.GRIDLINE_BROWSER || undefined,
    headless: true,
    args: ['--no-sandbox', '--disable-background-networking'],
  });
  try {
    const page = await browser.newPage({ viewport: { width: 1920, height: 1080 } });
    const errors = [];
    page.on('pageerror', e => errors.push(e.message));
    await page.goto('file://' + path.resolve(__dirname, '../preview/index.html'), { waitUntil: 'domcontentloaded' });
    await page.evaluate(() => document.fonts.ready);
    assert.equal(await page.evaluate(() => document.fonts.check('30px "Share Tech Mono"')), true);
    assert.deepEqual(await page.locator('.tile .name').allTextContents(), ['YouTube', 'YouTube TV', 'Netflix', 'Apple TV', 'Disney+', 'MLB', 'CHSN', 'Prime Video', 'Plex', 'HDMI 1']);
    assert.equal(await page.locator(':focus .name').textContent(), 'YouTube');
    assert.equal(await page.locator('.logo').textContent(), 'sirsean');
    assert.equal(await page.locator('h1').count(), 0);
    await page.screenshot({ path: path.resolve(__dirname, '../preview/gridline-concept.png') });
    await page.keyboard.press('ArrowRight');
    assert.equal(await page.locator(':focus .name').textContent(), 'YouTube TV');
    await page.keyboard.press('m');
    await page.getByRole('button', { name: 'Unpin from Home', exact: true }).click();
    assert.equal(await page.locator('.tile').count(), 9);
    await page.getByRole('button', { name: 'INPUTS', exact: true }).click();
    assert.equal(await page.locator('.tile').count(), 4);
    await page.keyboard.press('Enter');
    assert.equal(await page.locator('dialog').getAttribute('open'), '');
    await page.getByRole('button', { name: 'Close', exact: true }).click();
    await page.keyboard.press('Escape');
    assert.equal(await page.locator('[data-page="0"]').getAttribute('aria-selected'), 'true');
    await page.getByRole('button', { name: 'ALL APPS', exact: true }).click();
    await page.locator('.tile').first().focus();
    await page.keyboard.press('m');
    await page.getByRole('button', { name: 'Hide app', exact: true }).click();
    assert.equal(await page.locator('.tile').count(), 8);
    assert.deepEqual(errors, []);
    console.log('Preview passed: navigation, pinning, hiding, inputs, dialogs; no script errors.');
  } finally { await browser.close(); }
})().catch(e => { console.error(e); process.exitCode = 1; });
