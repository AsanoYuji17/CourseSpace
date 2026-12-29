import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import path from 'node:path';
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const { chromium } = require('../.tools/browser/node_modules/playwright');
const base = process.env.COURSE_EXPANSION_URL;
const database = process.env.COURSE_EXPANSION_DATABASE;
const scenario = process.env.COURSE_EXPANSION_SCENARIO;
const output = process.env.COURSE_EXPANSION_EVIDENCE;
const password = process.env.COURSE_DEMO_PASSWORD;
assert.ok(base && output && password);
assert.ok(['read', 'journey', 'race'].includes(scenario));
if (scenario !== 'read') assert.match(database, /^course_website_expand_test_[a-f0-9]{32}$/);
await fs.mkdir(output, { recursive: true });
const browser = await chromium.launch({ channel: 'chrome', headless: true });
const errors = [], checks = [], expectedHttpErrors = [], externalRequests = [];
const contexts = [];
const result = { database, scenario, passed: false, checks, errors, expectedHttpErrors, externalRequests };
const courses = ['数据库原理', 'Java 程序设计', '计算机网络', '操作系统', '数据结构', '软件工程'];
const openEnroll = '/student/classes/DEMO_OPEN/DB101/01/enroll';
async function context() {
  const ctx = await browser.newContext({ viewport: { width: 1440, height: 1000 }, serviceWorkers: 'block' });
  contexts.push(ctx);
  await ctx.route('**/*', async route => {
    if (new URL(route.request().url()).origin === new URL(base).origin) await route.continue();
    else { externalRequests.push(route.request().url()); await route.abort(); }
  });
  const page = await ctx.newPage();
  page.on('pageerror', error => errors.push(error.message));
  page.on('console', message => {
    if (message.type() === 'error' && !/Failed to load resource: the server responded with a status of (403|409)/.test(message.text())) errors.push(message.text());
  });
  page.on('response', response => {
    if (response.status() >= 400) {
      const info = { status: response.status(), path: new URL(response.url()).pathname };
      if ([403, 409].includes(info.status)) expectedHttpErrors.push(info);
      else errors.push(`${info.status} ${info.path}`);
    }
  });
  return { context: ctx, page };
}
async function go(page, route) { return page.goto(`${base}${route}`, { waitUntil: 'domcontentloaded' }); }
async function shot(page, label) { await page.screenshot({ path: path.join(output, `${label}.png`), fullPage: true }); }
async function click(page, label) { await page.getByRole('button', { name: label, exact: true }).click(); }
async function signIn(username) {
  const person = await context();
  await go(person.page, '/login');
  await person.page.getByLabel('账号', { exact: true }).fill(username);
  await person.page.getByLabel('密码', { exact: true }).fill(password);
  const target = username === 'admin' ? '/admin' : username.startsWith('T') ? '/teacher' : '/student';
  await Promise.all([person.page.waitForURL(`${base}${target}`), click(person.page, '登录')]);
  assert.equal(new URL(person.page.url()).pathname, target);
  return person;
}
async function signOut(person) {
  await click(person.page, '退出登录');
  assert.equal(new URL(person.page.url()).pathname, '/login');
  await person.context.close();
}
async function token(page) { return page.locator('input[name=_csrf]').first().inputValue(); }
async function post(page, route, fields, expected) {
  const response = await page.request.post(`${base}${route}`, { form: { _csrf: await token(page), ...fields }, maxRedirects: 0 });
  assert.equal(response.status(), expected, `${route}: expected ${expected}`);
  if (expected >= 400) expectedHttpErrors.push({ status: expected, path: route });
  return response;
}
async function denied(page, route) { assert.equal((await go(page, route)).status(), 403); }
async function catalog(page) {
  await go(page, '/courses');
  return page.locator('tbody tr').evaluateAll(rows => rows.map(row => [...row.cells].map(cell => cell.textContent.trim())));
}
async function seats(page) {
  const rows = await catalog(page);
  return rows.filter(cells => cells[0].includes('数据库原理') && cells[1].includes('选课开放'))
    .map(cells => ({ classNo: cells[2], capacity: Number(cells[4]), enrolled: Number(cells[5]), remaining: Number(cells[6]) }))
    .sort((a, b) => a.classNo.localeCompare(b.classNo));
}
async function ownGrade(person, course, expected) {
  await go(person.page, '/student/grades');
  const row = person.page.locator('tbody tr').filter({ hasText: course }).filter({ hasText: 'DEMO_CLOSED' });
  assert.equal(await row.count(), 1);
  assert.equal((await row.locator('td').last().innerText()).trim(), expected);
}
async function readonlySmoke(allAccounts) {
  const guest = await context();
  const rows = await catalog(guest.page);
  assert.equal(rows.length, 12);
  const expected = [
    ['选课开放', '数据库原理', '01', '张老师', 30, 29, 1],
    ['选课开放', '数据库原理', '02', '李老师', 30, 18, 12],
    ['选课开放', 'Java 程序设计', '01', '李老师', 30, 30, 0],
    ['选课开放', 'Java 程序设计', '02', '李老师', 30, 12, 18],
    ['选课开放', '计算机网络', '01', '王志远', 40, 26, 14],
    ['选课开放', '计算机网络', '02', '赵文博', 30, 0, 30],
    ['选课开放', '操作系统', '01', '陈思远', 30, 16, 14],
    ['选课开放', '数据结构', '01', '林晓彤', 30, 21, 9],
    ['选课开放', '软件工程', '01', '周雨晴', 30, 8, 22],
    ['选课结束', '数据库原理', '01', '张老师', 40, 30, 10],
    ['选课结束', 'Java 程序设计', '01', '李老师', 40, 25, 15],
    ['选课结束', '计算机网络', '01', '王志远', 40, 20, 20],
  ];
  for (const [term, course, number, teacher, capacity, enrolled, remaining] of expected) {
    const row = rows.filter(cells => cells[0].includes(course) && cells[1].includes(term) && cells[2] === number);
    assert.equal(row.length, 1, `${term}/${course}/${number}`);
    assert.deepEqual(row[0].slice(3), [teacher, String(capacity), String(enrolled), String(remaining)]);
  }
  const content = await guest.page.locator('body').innerText();
  for (const course of courses) assert.ok(content.includes(course));
  for (const secret of ['S004', '林知夏', '仅选课后可见']) assert.ok(!content.includes(secret));
  assert.equal(await guest.page.locator('table').evaluate(table => getComputedStyle(table).borderCollapse), 'collapse');
  await shot(guest.page, 'catalog-12-classes');
  await guest.page.setViewportSize({ width: 390, height: 844 });
  assert.ok(await guest.page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
  await shot(guest.page, 'catalog-mobile');
  checks.push('public catalog: 12 exact class/teacher/capacity counts, Chinese, privacy, local CSS and mobile');
  await guest.context.close();
  if (allAccounts) {
    const usernames = ['admin', ...Array.from({ length: 8 }, (_, i) => `T${String(i + 1).padStart(3, '0')}`), ...Array.from({ length: 60 }, (_, i) => `S${String(i + 1).padStart(3, '0')}`)];
    for (const username of usernames) {
      const person = await signIn(username);
      if (['admin', 'T003', 'S060'].includes(username)) await shot(person.page, `login-${username}`);
      await signOut(person);
    }
    checks.push('all 69 original/new fictional accounts: real login, correct role landing, POST logout');
  }
  const admin = await signIn('admin');
  for (const [route, count] of [['teachers', 8], ['students', 60], ['courses', 6], ['terms', 2], ['classes', 12]]) {
    await go(admin.page, `/admin/${route}`);assert.equal(await admin.page.locator('tbody tr').count(), count);
    await shot(admin.page, `admin-${route}`);
  }
  checks.push('administrator maintenance lists show expanded teachers/students/courses/terms/classes');
  await signOut(admin);
  const empty = await signIn('T007');await go(empty.page, '/teacher/classes/DEMO_OPEN/NET101/02');
  assert.ok((await empty.page.locator('body').innerText()).includes('该班暂无选课学生'));
  await shot(empty.page, 'empty-roster');await signOut(empty);
  checks.push('empty NET101-02 roster displays zero students');
  const multi = await signIn('S010');await go(multi.page, '/student/enrollments');
  assert.equal(await multi.page.locator('tbody tr').count(), 5);
  await shot(multi.page, 'student-five-courses');await signOut(multi);
  for (const [username, course, grade] of [['S001', 'DB101', '未录入'], ['S002', 'DB101', '0'], ['S003', 'DB101', '100'], ['S008', 'JAVA101', '未录入'], ['S009', 'NET101', '86']]) {
    const person = await signIn(username);await ownGrade(person, course, grade);
    await shot(person.page, `grade-${username}`);await signOut(person);
  }
  checks.push('personal grades: original NULL/0/100, new NULL/86 and five-course student');
}
try {
  if (scenario === 'race') {
    const a = await signIn('S006'), b = await signIn('S007');
    await go(a.page, '/student/classes');await go(b.page, '/student/classes');
    const statuses = await Promise.all([a, b].map(async person => {
      const response = await person.page.request.post(`${base}${openEnroll}`, { form: { _csrf: await token(person.page) }, maxRedirects: 0 });
      return response.status();
    }));
    assert.deepEqual([...statuses].sort(), [302, 409]);
    result.raceStatuses = statuses;
    const guest = await context();assert.equal((await seats(guest.page))[0].enrolled, 30);
    await shot(guest.page, 'race-final-30');
    const ownCounts = [];
    for (const [i, person] of [a, b].entries()) {
      await go(person.page, '/student/enrollments');ownCounts.push(await person.page.locator('tbody tr').count());
      await shot(person.page, `race-S00${i + 6}`);
    }
    assert.deepEqual(ownCounts.sort(), [0, 1]);
    checks.push('two independent login contexts compete from 29/30: exactly one 302, one 409, final 30/30');
  } else {
    await readonlySmoke(scenario === 'journey');
    if (scenario === 'journey') {
      const guest = await context(), student = await signIn('S004'), blocker = await signIn('S006');
      await go(student.page, '/student/courses/DB101/outline');
      assert.equal(await student.page.locator('ol li').count(), 5);assert.equal(await student.page.locator('ol a').count(), 0);
      await shot(student.page, 'S004-before-enrollment');
      const chapter = '/student/courses/DB101/chapters/1';await denied(student.page, chapter);
      await go(student.page, '/student/classes');
      await student.page.locator(`form[action="${openEnroll}"]`).getByRole('button', { name: '选课', exact: true }).click();
      assert.equal((await seats(guest.page))[0].enrolled, 30);
      await go(student.page, chapter);assert.ok((await student.page.locator('article').innerText()).includes('关系模型'));
      await shot(student.page, 'S004-enrolled-body');
      await go(blocker.page, '/student/classes');await post(blocker.page, openEnroll, {}, 409);
      await go(student.page, '/student/enrollments/DEMO_OPEN/DB101/01/drop');await click(student.page, '确认退课');
      assert.equal((await seats(guest.page))[0].enrolled, 29);await denied(student.page, chapter);
      await shot(student.page, 'S004-dropped-direct-denied');
      checks.push('S004: titles-only -> selects last seat -> reads body; other student rejected; drop restores 29 and revokes direct body');
      const duplicate = await signIn('S005');const before = await seats(guest.page);
      await go(duplicate.page, '/student/classes');await post(duplicate.page, '/student/classes/DEMO_OPEN/DB101/02/enroll', {}, 409);
      assert.deepEqual(await seats(guest.page), before);await shot(duplicate.page, 'S005-existing-other-class');
      checks.push('S005 cross-class duplicate denied and both class counts unchanged');
      const owner = await signIn('T005'), instructor = await signIn('T008');
      await go(owner.page, '/teacher/courses/DS101/outline');assert.ok(await owner.page.getByRole('link', { name: '发布章节', exact: true }).isVisible());
      const dsChapter = await owner.page.locator('ol li').first().locator('a').first().getAttribute('href');
      await owner.page.getByRole('link', { name: '修改', exact: true }).first().click();
      const body = await owner.page.getByLabel('章节正文', { exact: true }).inputValue();
      await owner.page.getByLabel('章节正文', { exact: true }).fill(`${body}\n副本权限验证：由课程负责人保存。`);await click(owner.page, '保存章节');
      await shot(owner.page, 'T005-owner-content');
      await denied(owner.page, '/teacher/classes/DEMO_OPEN/DS101/01');
      await denied(owner.page, '/teacher/classes/DEMO_OPEN/DS101/01/students/S010/grade');
      await shot(owner.page, 'T005-roster-denied');
      await go(instructor.page, '/teacher/classes/DEMO_OPEN/DS101/01');assert.equal(await instructor.page.locator('tbody tr').count(), 21);
      await shot(instructor.page, 'T008-roster-21');
      await go(instructor.page, dsChapter);assert.ok((await instructor.page.locator('article').innerText()).includes('副本权限验证'));
      await denied(instructor.page, `${dsChapter}/edit`);
      await post(instructor.page, dsChapter, { position: '1', title: '不应保存', body: '不应保存', externalUrl: '' }, 403);
      checks.push('T005 edits owned DS101 without teaching but cannot view/grade T008 roster; T008 views 21 students and saved shared body but cannot edit');
      const teacher = await signIn('T002'), learner = await signIn('S008');
      const target = '/teacher/classes/DEMO_CLOSED/JAVA101/01/students/S008/grade';
      await go(teacher.page, target);await teacher.page.getByLabel('最终成绩', { exact: true }).fill('88');await click(teacher.page, '核对成绩');
      assert.equal(await teacher.page.locator('#confirmed-grade').innerText(), '88');await shot(teacher.page, 'S008-grade-preview');
      await ownGrade(learner, 'JAVA101', '未录入');await shot(learner.page, 'S008-preview-not-written');
      await click(teacher.page, '确认录入');await ownGrade(learner, 'JAVA101', '88');await shot(learner.page, 'S008-grade-88');
      await post(teacher.page, target, { grade: '90' }, 409);
      await go(learner.page, '/student/grades?student=S009');
      assert.equal(await learner.page.locator('tbody tr').count(), 1);assert.equal(await learner.page.locator('tbody tr td').last().innerText(), '88');
      assert.ok(!(await learner.page.locator('tbody').innerText()).includes('NET101'));
      checks.push('S008: preview leaves NULL, confirm writes 88, repeat rejected; student parameter cannot expose S009 grade');
      await go(student.page, '/student/classes');await post(student.page, '/student/classes/DEMO_CLOSED/NET101/01/enroll', {}, 409);
      checks.push('closed-term enrollment remains rejected with spare capacity');
      for (const person of [student, blocker, duplicate, owner, instructor, teacher, learner]) await signOut(person);
    }
  }
  assert.deepEqual(errors, [], 'Unexpected browser console/page/HTTP errors');
  assert.deepEqual(externalRequests, [], 'Application must load entirely from local assets');
  result.passed = true;
} catch (error) {
  result.error = error.message;
  throw error;
} finally {
  await fs.writeFile(path.join(output, 'result.json'), JSON.stringify(result, null, 2));
  await browser.close();
}
console.log(`Expanded demonstration ${scenario}: ${checks.length} groups passed; unexpected errors 0.`);
