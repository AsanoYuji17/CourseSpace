import assert from 'node:assert/strict';
import { mkdir, writeFile } from 'node:fs/promises';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';
import path from 'node:path';
const require = createRequire(import.meta.url);
const { chromium } = require('../.tools/browser/node_modules/playwright');
const base = process.env.COURSE_AUTH_BASE_URL;
assert.ok(base, 'Run Test-Browser.ps1 -Final against its exclusive temporary database.');
const output = process.env.COURSE_JOURNEY_EVIDENCE_ROOT
  ? path.resolve(process.env.COURSE_JOURNEY_EVIDENCE_ROOT)
  : path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../docs/evidence/final/journey');
await mkdir(output, { recursive: true });
const browser = await chromium.launch({ channel: 'chrome', headless: true });
const errors = [], expectedHttpErrors = [], externalRequests = [], checks = [], allowed = new Set();
const time = delta => new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23' }).format(new Date(Date.now() + delta)).replace(' ', 'T');
const day = 86400000, title = '最终演示课程', termTitle = '最终演示学期';
const outline = '/teacher/courses/F_COURSE/outline', studentOutline = '/student/courses/F_COURSE/outline';
async function go(page, route) { return page.goto(`${base}${route}`, { waitUntil: 'networkidle' }); }
async function click(page, name) { await page.getByRole('button', { name, exact: true }).click(); await page.waitForLoadState('networkidle'); }
async function link(page, name) { await page.getByRole('link', { name, exact: true }).click(); await page.waitForLoadState('networkidle'); }
async function shot(page, name) { await page.screenshot({ path: path.join(output, `${name}.png`), fullPage: true }); }
async function actor(username) {
  const context = await browser.newContext({ viewport: { width: 1440, height: 1000 }, serviceWorkers: 'block' });
  await context.route('**/*', async route => {
    if (new URL(route.request().url()).origin === new URL(base).origin) await route.continue();
    else { externalRequests.push(route.request().url()); await route.abort(); }
  });
  const page = await context.newPage(); watch(page);
  await go(page, '/login'); await page.getByLabel('账号', { exact: true }).fill(username); await page.getByLabel('密码', { exact: true }).fill('Demo@2026'); await click(page, '登录');
  assert.equal(new URL(page.url()).pathname, username === 'admin' ? '/admin' : username.startsWith('F_T') ? '/teacher' : '/student');
  return { context, page };
}
function watch(page) {
  page.on('dialog', async dialog => {
    if (dialog.type() === 'beforeunload') return dialog.accept();
    errors.push(`Unexpected dialog: ${dialog.message()}`); await dialog.dismiss();
  });
  page.on('pageerror', e => errors.push(e.message));
  page.on('console', m => { if (m.type() === 'error' && ![...allowed].some(code => m.text().includes(String(code)))) errors.push(m.text()); });
  page.on('response', r => { if (r.status() >= 400) { if (allowed.has(r.status())) expectedHttpErrors.push({ status: r.status(), path: new URL(r.url()).pathname }); else errors.push(`${r.status()} ${r.url()}`); } });
}
async function denied(page, route, name) {
  allowed.add(403); const response = await go(page, route); assert.equal(response.status(), 403);
  assert.ok(!(await page.content()).includes('演示共享正文')); if (name) await shot(page, name); allowed.delete(403);
}
async function post(page, route, fields, status) {
  const _csrf = await page.locator('input[name=_csrf]').first().inputValue();
  const response = await page.request.post(`${base}${route}`, { form: { ...fields, _csrf }, maxRedirects: 0 });
  assert.equal(response.status(), status); if (status >= 400) expectedHttpErrors.push({ status, path: route }); return response;
}
function classRow(page, teacher) { return page.locator('tbody tr').filter({ hasText: title }).filter({ hasText: teacher }); }
async function choose(page, teacher) { await classRow(page, teacher).getByRole('button', { name: '选课', exact: true }).click(); await page.waitForLoadState('networkidle'); }
async function drop(page) { await go(page, '/student/enrollments'); await page.locator('tbody tr').filter({ hasText: title }).getByRole('link', { name: '退课', exact: true }).click(); await page.waitForLoadState('networkidle'); await click(page, '确认退课'); }
async function grade(page, student, score) {
  await go(page, `/teacher/classes/F_TERM/F_COURSE/02/students/${student}/grade`);
  await page.getByLabel('最终成绩', { exact: true }).fill(score); await click(page, '核对成绩');
  assert.equal(await page.locator('#confirmed-grade').innerText(), score); await shot(page, `confirm-${score}`); await click(page, '确认录入');
}
try {
  const admin = await actor('admin');
  for (const [section, label, code, name] of [
    ['teachers','工号','F_T1','最终张老师'], ['teachers','工号','F_T2','最终李老师'],
    ['students','学号','F_S1','最终学生甲'], ['students','学号','F_S2','最终学生乙'], ['students','学号','F_S3','最终抢课甲'], ['students','学号','F_S4','最终抢课乙']
  ]) {
    await go(admin.page, `/admin/${section}/new`); await admin.page.getByLabel(label, { exact: true }).fill(code);
    await admin.page.getByLabel('姓名', { exact: true }).fill(name); await admin.page.getByLabel('初始密码', { exact: true }).fill('Demo@2026'); await click(admin.page, '保存');
    assert.equal(new URL(admin.page.url()).pathname, `/admin/${section}`);
  }
  await go(admin.page, '/admin/courses/new'); await admin.page.getByLabel('课程代码', { exact: true }).fill('F_COURSE');
  await admin.page.getByLabel('课程名称', { exact: true }).fill(title); await admin.page.getByLabel('课程简介', { exact: true }).fill('管理员建档到学生查分的完整演示。'); await admin.page.getByLabel('课程负责人', { exact: true }).selectOption('F_T1'); await click(admin.page, '保存');
  await go(admin.page, '/admin/terms/new'); await admin.page.getByLabel('学期代码', { exact: true }).fill('F_TERM'); await admin.page.getByLabel('学期名称', { exact: true }).fill(termTitle);
  await admin.page.getByLabel('选退课开始时间', { exact: true }).fill(time(-day)); await admin.page.getByLabel('选退课截止时间', { exact: true }).fill(time(day)); await click(admin.page, '保存');
  for (const [number, teacher, capacity] of [['01','F_T1','1'],['02','F_T2','2']]) {
    await go(admin.page, '/admin/classes/new'); await admin.page.getByLabel('学期', { exact: true }).selectOption('F_TERM'); await admin.page.getByLabel('课程', { exact: true }).selectOption('F_COURSE');
    await admin.page.getByLabel('班号', { exact: true }).fill(number); await admin.page.getByLabel('授课教师', { exact: true }).selectOption(teacher); await admin.page.getByLabel('容量', { exact: true }).fill(capacity); await click(admin.page, '保存');
  }
  await shot(admin.page, '01-admin-created-two-classes');
  const firstTeacher = await actor('F_T1'), secondTeacher = await actor('F_T2'), first = await actor('F_S1'), second = await actor('F_S2');
  checks.push('administrator creates two teachers, four students with working accounts, a course, an open term and two classes entirely through real forms');

  await go(firstTeacher.page, '/teacher/courses/F_COURSE/chapters/new'); await firstTeacher.page.getByLabel('章节序号', { exact: true }).fill('1'); await firstTeacher.page.getByLabel('章节标题', { exact: true }).fill('最终共享章节');
  await firstTeacher.page.getByLabel('章节正文', { exact: true }).fill('演示共享正文：两班共用，只有当前负责人可维护。'); await firstTeacher.page.getByLabel('外部资料链接（可选）', { exact: true }).fill('https://example.com/course'); await click(firstTeacher.page, '发布章节');
  const teacherChapter = await firstTeacher.page.getByRole('link', { name: '最终共享章节', exact: true }).getAttribute('href');
  const chapterId = teacherChapter.split('/').at(-1), chapter = `/student/courses/F_COURSE/chapters/${chapterId}`;
  await go(first.page, studentOutline); assert.equal(await first.page.locator('ol a').count(), 0); assert.ok(!(await first.page.content()).includes('演示共享正文')); await shot(first.page, '02-outline-before-enrollment');
  const stale = await first.context.newPage(); watch(stale); await go(stale, '/student/classes');
  await go(first.page, '/student/classes'); await choose(first.page, '最终张老师');
  allowed.add(409); await choose(stale, '最终李老师'); assert.ok((await stale.getByRole('alert').innerText()).includes('该学期已选这门课程')); await shot(stale, '03-cross-class-duplicate-denied'); allowed.delete(409);
  await go(second.page, '/student/classes'); await choose(second.page, '最终李老师');
  for (const person of [first, second]) { await go(person.page, chapter); assert.ok((await person.page.locator('article').innerText()).includes('演示共享正文')); }
  await shot(second.page, '04-shared-material-two-classes');
  await denied(secondTeacher.page, `${teacherChapter}/edit`);
  await denied(firstTeacher.page, '/teacher/classes/F_TERM/F_COURSE/02/students/F_S2/grade');
  checks.push('title-only outline before enrollment; same-term cross-class duplicate denied; both classes read the same material; responsibility gives no other-class grading rights');

  await go(firstTeacher.page, `${teacherChapter}/edit`);
  await go(admin.page, '/admin/courses/F_COURSE/edit'); await admin.page.getByLabel('课程负责人', { exact: true }).selectOption('F_T2'); await click(admin.page, '保存');
  allowed.add(403); await click(firstTeacher.page, '保存章节'); assert.ok((await firstTeacher.page.getByRole('alert').innerText()).includes('没有该内容')); await shot(firstTeacher.page, '05-old-owner-denied'); allowed.delete(403);
  await go(secondTeacher.page, `${teacherChapter}/edit`); await secondTeacher.page.getByLabel('章节正文', { exact: true }).fill('演示共享正文：新负责人接管已有章节。'); await click(secondTeacher.page, '保存章节');
  await go(second.page, chapter); assert.ok((await second.page.locator('article').innerText()).includes('新负责人接管')); await shot(second.page, '06-new-owner-existing-content');
  checks.push('ownership transfer preserves the original chapter and instructor assignments; old live form fails and new owner updates the same material');

  await drop(first.page); await denied(first.page, chapter, '07-drop-revokes-direct-body');
  await go(first.page, '/student/classes'); await choose(first.page, '最终李老师');
  await go(admin.page, '/admin/classes'); const rows = admin.page.locator('tbody tr').filter({ hasText: 'F_COURSE' });
  assert.deepEqual((await rows.filter({ hasText: '最终张老师' }).locator('td').allTextContents()).slice(4,7), ['1','0','1']);
  assert.deepEqual((await rows.filter({ hasText: '最终李老师' }).locator('td').allTextContents()).slice(4,7), ['2','2','0']); await shot(admin.page, '08-drop-reselection-live-counts');
  checks.push('dropping the only enrollment revokes direct body access; reselecting the other teacher updates both class counts immediately');

  const racerOne = await actor('F_S3'), racerTwo = await actor('F_S4'); await go(racerOne.page, '/student/classes'); await go(racerTwo.page, '/student/classes');
  const pick = '/student/classes/F_TERM/F_COURSE/01/enroll';
  const responseOne = racerOne.page.waitForResponse(r => new URL(r.url()).pathname === pick && r.request().method() === 'POST');
  const responseTwo = racerTwo.page.waitForResponse(r => new URL(r.url()).pathname === pick && r.request().method() === 'POST');
  allowed.add(409); await Promise.all([choose(racerOne.page, '最终张老师'), choose(racerTwo.page, '最终张老师')]);
  const statuses = [(await responseOne).status(), (await responseTwo).status()]; assert.deepEqual([...statuses].sort(), [302,409]);
  const raceWinner = statuses[0] === 302 ? racerOne : racerTwo, raceLoser = raceWinner === racerOne ? racerTwo : racerOne;
  const winnerId = statuses[0] === 302 ? 'F_S3' : 'F_S4'; await shot(raceLoser.page, '09-last-seat-loser'); allowed.delete(409);
  checks.push('two newly created student sessions compete for the remaining single seat; exactly one succeeds');

  await go(admin.page, '/admin/terms/F_TERM/edit'); await admin.page.getByLabel('选退课截止时间', { exact: true }).fill(time(-60000)); await click(admin.page, '保存');
  await go(first.page, '/student/enrollments'); await post(first.page, '/student/enrollments/F_TERM/F_COURSE/02/drop', {}, 409);
  await go(raceLoser.page, '/student/classes'); await post(raceLoser.page, pick, {}, 409);
  await go(firstTeacher.page, `/teacher/classes/F_TERM/F_COURSE/01/students/${winnerId}/grade`);
  await post(firstTeacher.page, `/teacher/classes/F_TERM/F_COURSE/01/students/${winnerId}/grade`, { grade: '1.5' }, 400);
  checks.push('administrator closes the real term; both direct enrollment and drop are refused, and raw decimal grade input is rejected');

  await grade(secondTeacher.page, 'F_S1', '0'); await grade(secondTeacher.page, 'F_S2', '100'); await shot(secondTeacher.page, '10-final-roster-zero-full');
  for (const [person, expected] of [[first,'0'],[second,'100']]) {
    await go(person.page, '/student/grades'); const own = person.page.locator('tbody tr').filter({ hasText: title }); assert.equal(await own.locator('td').last().innerText(), expected);
    assert.ok(!(await person.page.locator('body').innerText()).includes(expected === '0' ? '最终学生乙' : '最终学生甲'));
    await shot(person.page, `11-student-grade-${expected}`);
  }
  await post(secondTeacher.page, '/teacher/classes/F_TERM/F_COURSE/02/students/F_S1/grade', { grade: '50' }, 409);
  await denied(secondTeacher.page, '/teacher/classes/F_TERM/F_COURSE/01');
  await go(firstTeacher.page, '/teacher/classes/F_TERM/F_COURSE/01'); assert.equal(await firstTeacher.page.locator('tbody tr td').nth(2).innerText(), '未录入');
  checks.push('after cutoff the assigned teacher confirms zero and 100, students immediately read their own grades, repeat overwrite and other-class roster access fail, and NULL remains distinct');

  for (const person of [admin, firstTeacher, secondTeacher, first, second, raceWinner, raceLoser]) {
    await go(person.page, '/home'); await click(person.page, '退出登录'); assert.equal(new URL(person.page.url()).pathname, '/login');
  }
  checks.push('all three roles finish the integrated demonstration using POST logout in a fresh packaged-JAR process with no external browser resources');
  assert.deepEqual(errors, []); assert.deepEqual(externalRequests, []);
  const result = { checkedAt: new Date().toISOString(), browser: await browser.version(), passed: checks.length, failed: 0, checks,
    lastSeatStatuses: statuses, unexpectedConsoleErrors: errors, expectedHttpErrors, externalRequests,
    fixture: 'all new records created through administrator UI in an exclusive temporary database; production demo is unchanged',
    limitations: ['External requests are blocked in Chrome; the computer network adapter was not disconnected.'] };
  await writeFile(path.join(output, 'final-journey-result.json'), JSON.stringify(result, null, 2)+'\n'); console.log(JSON.stringify(result,null,2));
} finally { await browser.close(); }
