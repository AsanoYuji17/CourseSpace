import assert from 'node:assert/strict';
import { mkdir, writeFile } from 'node:fs/promises';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';
import path from 'node:path';

const require = createRequire(import.meta.url);
const { chromium } = require('../.tools/browser/node_modules/playwright');
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const output = path.join(root, process.env.COURSE_EVIDENCE_ROOT || 'docs/evidence/final/regression');
await mkdir(output, { recursive: true });
const base = process.env.COURSE_AUTH_BASE_URL;
assert.ok(base, 'Run Test-Browser.ps1: grade mutations require the exclusive temporary database.');
const browser = await chromium.launch({ channel: 'chrome', headless: true });
const errors = [], expectedHttpErrors = [], externalRequests = [], checks = [];
const allowed = new Set();
const roster = '/teacher/classes/BG_CLOSED/BG_GRADES/01';
const target = `${roster}/students/BG_S1/grade`;
async function go(page, route) { return page.goto(`${base}${route}`, { waitUntil: 'networkidle' }); }
async function click(page, name) { await page.getByRole('button', { name, exact: true }).click(); await page.waitForLoadState('networkidle'); }
async function link(page, name) { await page.getByRole('link', { name, exact: true }).click(); await page.waitForLoadState('networkidle'); }
async function shot(page, name) { await page.screenshot({ path: path.join(output, `${name}.png`), fullPage: true }); }
async function signIn(username) {
  const context = await browser.newContext({ viewport: { width: 1440, height: 1000 }, serviceWorkers: 'block' });
  await context.route('**/*', async route => {
    if (new URL(route.request().url()).origin === new URL(base).origin) await route.continue();
    else { externalRequests.push(route.request().url()); await route.abort(); }
  });
  const page = await context.newPage();
  page.on('pageerror', error => errors.push(error.message));
  page.on('dialog', async dialog => {
    if (dialog.type() === 'beforeunload') return dialog.accept();
    errors.push(`Unexpected dialog: ${dialog.message()}`); await dialog.dismiss();
  });
  page.on('console', message => { if (message.type() === 'error' && ![...allowed].some(code => message.text().includes(String(code)))) errors.push(message.text()); });
  page.on('response', response => {
    if (response.status() >= 400) {
      if (allowed.has(response.status())) expectedHttpErrors.push({ status: response.status(), path: new URL(response.url()).pathname });
      else errors.push(`${response.status()} ${response.url()}`);
    }
  });
  await go(page, '/login'); await page.getByLabel('账号', { exact: true }).fill(username);
  await page.getByLabel('密码', { exact: true }).fill('Demo@2026'); await click(page, '登录');
  return { context, page };
}
async function denied(page, route, name) {
  allowed.add(403); const response = await go(page, route); assert.equal(response.status(), 403);
  assert.ok(!(await page.content()).includes('待录分学生'));
  if (name) await shot(page, name); allowed.delete(403);
}
function studentRow(page, name) { return page.locator('tbody tr').filter({ hasText: name }); }
function gradeRow(page, term = 'BG_CLOSED') { return page.locator('tbody tr').filter({ hasText: 'BG_GRADES' }).filter({ hasText: term }); }
async function apiPost(page, route, grade, status, withCsrf = true) {
  const csrf = await page.locator('input[name=_csrf]').first().inputValue();
  const result = await page.request.post(`${base}${route}`, { form: withCsrf ? { _csrf: csrf, grade } : { grade }, maxRedirects: 0 });
  assert.equal(result.status(), status); if (status >= 400) expectedHttpErrors.push({ status, path: route }); return result;
}
async function preview(page, route, grade) { await go(page, route); await page.getByLabel('最终成绩', { exact: true }).fill(grade); await click(page, '核对成绩'); }
async function mobile(page, label, name) {
  await page.setViewportSize({ width: 390, height: 844 });
  assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
  if (label) { const scroller = page.getByLabel(label, { exact: true }); await scroller.evaluate(e => { e.scrollLeft = e.scrollWidth; }); assert.ok(await scroller.evaluate(e => e.scrollLeft > 0)); }
  await shot(page, name); await page.setViewportSize({ width: 1440, height: 1000 });
}

try {
  const teacher = await signIn('T001'), other = await signIn('T002'), owner = await signIn('BG_OWNER'), student = await signIn('BG_S1');
  await link(teacher.page, '我的教学班');
  const classRow = teacher.page.locator('tbody tr').filter({ hasText: 'BG_GRADES' }).filter({ hasText: 'BG_CLOSED' });
  assert.equal(await classRow.count(), 1); assert.equal((await classRow.locator('td').nth(3).innerText()).replace(/\s+/g, ''), '5/3/2');
  await shot(teacher.page, 'teacher-classes'); await mobile(teacher.page, '教师教学班列表', 'teacher-classes-mobile');
  await go(teacher.page, '/teacher/classes/BG_CLOSED/BG_SWITCH/EMPTY'); assert.ok((await teacher.page.locator('body').innerText()).includes('该班暂无选课学生。')); await shot(teacher.page, 'empty-roster');
  await link(owner.page, '我的教学班'); assert.ok((await owner.page.locator('body').innerText()).includes('暂无本人授课的教学班。'));
  checks.push('teacher navigation lists only assigned classes with live capacity counts; empty classes and owner-only teachers have clear empty states; mobile table scrolls');

  await go(teacher.page, roster);
  assert.equal((await studentRow(teacher.page, 'BG_ZERO').locator('td').nth(2).innerText()), '0');
  assert.equal((await studentRow(teacher.page, 'BG_FULL').locator('td').nth(2).innerText()), '100');
  assert.equal((await studentRow(teacher.page, 'BG_S1').locator('td').nth(2).innerText()), '未录入');
  assert.ok(!(await teacher.page.locator('tbody').innerText()).includes('另一班学生')); await shot(teacher.page, 'roster-grade-boundaries');
  await mobile(teacher.page, '本班学生名单', 'roster-mobile');
  await denied(other.page, roster, 'other-class-roster-denied'); await denied(owner.page, target, 'owner-cannot-grade');
  checks.push('roster shows NULL, zero and 100 distinctly; another class instructor and the course owner without this teaching assignment are denied');

  const openRoster = '/teacher/classes/DEMO_OPEN/BG_GRADES/01'; await go(teacher.page, openRoster);
  assert.equal(await teacher.page.getByRole('link', { name: '录入最终成绩', exact: true }).count(), 0); await shot(teacher.page, 'open-term-no-grading');
  await apiPost(teacher.page, `${openRoster}/students/BG_S1/grade`, '60', 409);
  checks.push('before enrollment cutoff no grade action is offered; a direct final POST is also refused');

  await go(teacher.page, target); await teacher.page.getByLabel('最终成绩', { exact: true }).fill('75');
  await mobile(teacher.page, null, 'grade-form-mobile'); await shot(teacher.page, 'grade-form'); await click(teacher.page, '核对成绩');
  assert.equal(await teacher.page.locator('#confirmed-grade').innerText(), '75'); assert.ok((await teacher.page.locator('dl').innerText()).includes('BG_S1'));
  await shot(teacher.page, 'grade-confirmation');
  await link(student.page, '我的成绩'); assert.equal(await gradeRow(student.page).locator('td').last().innerText(), '未录入'); await shot(student.page, 'student-before-confirmation');
  checks.push('a separate confirmation page names the actual student and score; preview alone does not write a grade');

  const secondTeacher = await signIn('T001'); await go(secondTeacher.page, target);
  await secondTeacher.page.getByLabel('最终成绩', { exact: true }).fill('101'); await secondTeacher.page.locator('form.maintenance-form').evaluate(form => { form.noValidate = true; });
  allowed.add(400); await click(secondTeacher.page, '核对成绩'); assert.ok((await secondTeacher.page.getByRole('alert').innerText()).includes('0 至 100')); await shot(secondTeacher.page, 'invalid-score'); allowed.delete(400);
  for (const invalid of ['1.5', '100.0', '1e2', '-1', '']) await apiPost(secondTeacher.page, target, invalid, 400);
  await apiPost(secondTeacher.page, target, '50', 403, false);
  checks.push('server rejects out-of-range scores, decimals, scientific notation, negatives, empty scores and missing CSRF without writing');

  await preview(secondTeacher.page, target, '85');
  const pendingOne = teacher.page.waitForResponse(r => new URL(r.url()).pathname === target && r.request().method() === 'POST');
  const pendingTwo = secondTeacher.page.waitForResponse(r => new URL(r.url()).pathname === target && r.request().method() === 'POST');
  allowed.add(409); await Promise.all([click(teacher.page, '确认录入'), click(secondTeacher.page, '确认录入')]);
  const statuses = [(await pendingOne).status(), (await pendingTwo).status()]; assert.deepEqual([...statuses].sort(), [302, 409]);
  const winner = statuses[0] === 302 ? teacher : secondTeacher, loser = winner === teacher ? secondTeacher : teacher, savedGrade = statuses[0] === 302 ? '75' : '85';
  assert.equal(await studentRow(winner.page, 'BG_S1').locator('td').nth(2).innerText(), savedGrade);
  await shot(winner.page, 'grade-saved'); await shot(loser.page, 'duplicate-grade-denied'); allowed.delete(409);
  await go(student.page, '/student/grades'); assert.equal(await gradeRow(student.page).locator('td').last().innerText(), savedGrade); await shot(student.page, 'student-own-grade');
  const zero = await signIn('BG_ZERO'); await go(zero.page, '/student/grades?studentNo=BG_S1'); assert.equal(await gradeRow(zero.page).locator('td').last().innerText(), '0');
  await mobile(zero.page, '本人成绩列表', 'student-grade-mobile');
  const empty = await signIn('BG_EMPTY'); await link(empty.page, '我的成绩'); assert.ok((await empty.page.locator('body').innerText()).includes('你还没有选课，暂无成绩记录。')); await shot(empty.page, 'empty-grades');
  checks.push('two real teacher sessions confirm competing scores: exactly one writes; the student sees that score immediately; forged student query parameters cannot reveal it to another student');

  const reassignment = '/teacher/classes/BG_CLOSED/BG_SWITCH/01/students/BG_S1/grade';
  await preview(teacher.page, reassignment, '90');
  const admin = await signIn('admin'); await go(admin.page, '/admin/classes/BG_CLOSED/BG_SWITCH/01/edit');
  await admin.page.getByLabel('授课教师', { exact: true }).selectOption('T002'); await click(admin.page, '保存');
  allowed.add(403); await click(teacher.page, '确认录入'); assert.ok((await teacher.page.getByRole('alert').innerText()).includes('当前授课教师')); await shot(teacher.page, 'old-instructor-confirmation-denied'); allowed.delete(403);
  await preview(other.page, reassignment, '90'); await click(other.page, '确认录入'); assert.equal(await studentRow(other.page, 'BG_S1').locator('td').nth(2).innerText(), '90');
  checks.push('administrator reassignment invalidates an already-open old instructor confirmation; the new instructor can record the grade using the existing session');

  await go(winner.page, roster);
  for (const id of ['BG_ZERO', 'BG_FULL']) {
    assert.equal(await studentRow(winner.page, id).getByRole('link', { name: '录入最终成绩', exact: true }).count(), 0);
    await apiPost(winner.page, `${roster}/students/${id}/grade`, '50', 409);
  }
  await go(winner.page, roster); assert.equal(await studentRow(winner.page, 'BG_ZERO').locator('td').nth(2).innerText(), '0'); assert.equal(await studentRow(winner.page, 'BG_FULL').locator('td').nth(2).innerText(), '100');
  checks.push('zero and full marks stay immutable after direct repeat requests; no edit or reset action is present');
  assert.deepEqual(errors, []); assert.deepEqual(externalRequests, []);
  const result = { checkedAt: new Date().toISOString(), browser: await browser.version(), passed: checks.length, failed: 0, checks, concurrentStatuses: statuses,
    savedGrade: Number(savedGrade), unexpectedConsoleErrors: errors, expectedHttpErrors, externalRequests, fixture: 'exclusive temporary SQL Server database; demo grades untouched' };
  await writeFile(path.join(output, 'grades-browser-result.json'), JSON.stringify(result, null, 2) + '\n'); console.log(JSON.stringify(result, null, 2));
} finally { await browser.close(); }
