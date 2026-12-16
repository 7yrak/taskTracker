const { chromium } = require('playwright-core');
const { AxeBuilder } = require('@axe-core/playwright');
const path = require('node:path');
const fs = require('node:fs');
const origin = 'http://tasktracker.test';
const dist = path.resolve('dist/frontend/browser');
const today = '2026-12-14';
const people = [
  {
    id: 1,
    name: 'Ana Reyes',
    email: 'ana@example.invalid',
    role: 'Analista',
    createdAt: today,
    projectNames: ['Portal'],
    taskCount: 1,
    active: true,
    minutes: [480, 480, 480, 480, 480, 0, 0],
    region: 'CL',
  },
];
const projects = [
  {
    id: 1,
    name: 'Portal',
    status: 'IN_PROGRESS',
    color: '#215b7a',
    createdAt: today,
    totalTasks: 1,
    doneTasks: 0,
    inProgressTasks: 1,
    memberCount: 1,
    closed: false,
    effortMinutes: 4800,
    startsOn: today,
  },
];
const tasks = [
  {
    id: 1,
    title: 'Revisar informe',
    status: 'IN_PROGRESS',
    priority: 'HIGH',
    projectId: 1,
    projectName: 'Portal',
    projectColor: '#215b7a',
    assigneeIds: [1],
    assigneeNames: ['Ana Reyes'],
    startDate: today,
    dueDate: '2026-12-18',
    createdAt: today,
    updatedAt: today,
    progressActual: 40,
    hasChildren: false,
  },
];
// Colores personalizados que se prueban en las rutas «-custom»: deben seguir cumpliendo contraste.
const customTheme = { accent: '#0A5F3C', header: '#17344A', red: '#B00020', blue: '#1D4ED8', holiday: '#7C3AED', overload: '#FFB4B4' };
function fixture(u, custom) {
  const a = u.pathname;
  let json;
  if (a.endsWith('/theme')) json = custom ? customTheme : {};
  else if (a.endsWith('/auth/session')) json = { username: 'demo', legacyUserId: '1' };
  else if (a.endsWith('/detail'))
    json = { project: projects[0], tasks, members: people, overtime: [] };
  else if (a.endsWith('/tasks')) json = tasks;
  else if (a.endsWith('/stats'))
    json = {
      totalTasks: 1,
      todoTasks: 0,
      inProgressTasks: 1,
      inReviewTasks: 0,
      doneTasks: 0,
      blockedTasks: 0,
      totalProjects: 1,
      totalMembers: 1,
      overdueTasks: 0,
      staleTasks7Days: 0,
      staleTasks14Days: 0,
      staleTasks30Days: 0,
      blockedAverageAgeDays: 0,
      blockedMaxAgeDays: 0,
      tasksByProject: [{ projectName: 'Portal', color: '#215b7a', count: 1, doneCount: 0 }],
      tasksByPriority: { HIGH: 1 },
      cycleTimeByStatus: [],
      memberLoad: [],
      slaByProject: [],
      slaByMember: [],
    };
  else if (a.endsWith('/catalogs'))
    json = [
      {
        catalog: 'PROJECT_STATUS',
        code: 'ACTIVE',
        label: 'En curso',
        color: '#215b7a',
        active: true,
        sortOrder: 1,
      },
    ];
  else if (a.endsWith('/overtime'))
    json = [
      {
        id: 1,
        projectId: 1,
        projectName: 'Portal',
        person: 'Ana Reyes',
        topic: 'Informe mensual',
        date: today,
        hours: 2,
        client: 'Demo',
        sentToManagement: false,
      },
    ];
  else if (a.endsWith('/setup')) json = { people, projects, today };
  else if (a.endsWith('/overview'))
    json = {
      today,
      people: [
        {
          member: people[0],
          freeFrom: today,
          freePercentToday: 100,
          segments: [],
          upcoming: [],
          freeMinutes30: 4800,
          availableMinutes30: 4800,
        },
      ],
      others: [],
      projects: [],
      horizonEnd: '2027-12-14',
    };
  else if (a.endsWith('/board'))
    json = {
      start: u.searchParams.get('from'),
      end: u.searchParams.get('to'),
      projects,
      people: [
        {
          member: people[0],
          days: Array.from({ length: 14 }, (_, i) => ({
            date: '2026-12-' + (10 + i),
            available: 480,
            assigned: 0,
            free: 480,
            overload: 0,
            status: 'FREE',
            allocations: [],
            absences: [],
            away: 0,
          })),
        },
      ],
      calendarDocumented: true,
    };
  else if (a.endsWith('/default-week')) json = people[0].minutes;
  else if (a.endsWith('/production-incidents'))
    json = [1, 2, 3].map((priority, i) => ({
      row: {
        number: 'INC-00' + priority,
        summary: ['Acceso al portal', 'Carga de informes', 'Actualización de datos'][i],
        priority,
        status: 'Open',
        openedAt: '2026-12-10T12:00:00',
        targetAt: i === 0 ? '2026-12-11T10:00:00' : '2027-01-12T10:00:00',
        assignee: 'Ana Reyes',
      },
      assigneeId: 1,
    }));
  else if (a.endsWith('/members')) json = people;
  else if (a.endsWith('/projects')) json = projects;
  else if (a.endsWith('/reminders')) json = [];
  return json;
}
function smallTargets() {
  return [
    ...document.querySelectorAll(
      'a[href],button,input:not([type=hidden]),select,textarea,summary,[role=button],[role=link],[role=checkbox],[role=radio],[role=switch],[role=tab],[role=combobox],[tabindex="0"]',
    ),
  ]
    .filter((e) => e.checkVisibility({ opacityProperty: true, visibilityProperty: true }))
    .flatMap((e) => {
      const { width, height } = e.getBoundingClientRect();
      return width >= 44 && height >= 44
        ? []
        : [e.outerHTML.slice(0, 130) + ' ' + width + 'x' + height];
    });
}
async function check(browser, route, width, theme, custom = false) {
  const mobile = width === 390;
  const context = await browser.newContext({
    viewport: { width, height: mobile ? 844 : 920 },
    isMobile: mobile,
    hasTouch: mobile,
    colorScheme: theme,
    locale: 'es-CL',
    timezoneId: 'America/Santiago',
    reducedMotion: 'reduce',
    serviceWorkers: 'block',
  });
  const errors = [];
  const responses = new Set();
  try {
    const page = await context.newPage();
    page.on('pageerror', (e) => errors.push(e.message));
    await page.clock.setFixedTime(new Date(today + 'T12:00:00-03:00'));
    await page.addInitScript((t) => localStorage.setItem('theme', t), theme);
    await context.route('**/*', (r) => {
      const u = new URL(r.request().url());
      if (u.origin !== origin) return r.abort();
      if (
        u.pathname === '/tasktracker/auth/session' ||
        u.pathname.startsWith('/tasktracker-api/')
      ) {
        const json = fixture(u, custom);
        if (json !== undefined && r.request().method() === 'GET') {
          responses.add(u.pathname.split('/').pop());
          return r.fulfill({ json });
        }
        errors.push(u.pathname);
        return r.fulfill({ status: 404, json: {} });
      }
      const file = path.resolve(
        dist,
        r.request().isNavigationRequest() ? 'index.html' : u.pathname.slice('/tasktracker/'.length),
      );
      if (!file.startsWith(dist + path.sep) || !fs.existsSync(file)) {
        errors.push(u.pathname);
        return r.abort();
      }
      return r.fulfill({ path: file });
    });
    const url = origin + '/tasktracker/' + route;
    await page.goto(url, { waitUntil: 'networkidle' });
    const required = {
      projects: 'projects',
      'projects/1': 'detail',
      tasks: 'tasks',
      team: 'members',
      dashboard: 'stats',
      incidentes: 'production-incidents',
      capacity: 'board',
      settings: 'catalogs',
    };
    if (!responses.has(required[route])) errors.push('Faltan datos: ' + required[route]);
    if (page.url() !== url || !(await page.locator('h1').first().isVisible()))
      errors.push('Pantalla incorrecta: ' + page.url());
    if ((await page.locator('body.dark-theme').count()) !== Number(theme === 'dark'))
      errors.push('Tema incorrecto');
    if (custom && route === 'settings') {
      await page.getByRole('button', { name: 'Colores y marca' }).click();
      await page.locator('app-theme-settings .preview').waitFor();
    }
    if (custom && !(await page.evaluate(() => document.body.style.getPropertyValue('--accent'))))
      errors.push('Los colores personalizados no se aplicaron');
    await page.evaluate(() => document.fonts.ready.then(() => true));
    const name = route.replace('/', '-') + '-' + width + '-' + theme + (custom ? '-custom' : '');
    await page.screenshot({
      path: 'visual-results/' + name + '.png',
      fullPage: true,
      animations: 'disabled',
    });
    if (mobile) errors.push(...(await page.evaluate(smallTargets)));
    const { violations } = await new AxeBuilder({ page }).analyze();
    for (const v of violations)
      for (const n of v.nodes) errors.push([v.id, n.target, n.failureSummary]);
    console.log(name, JSON.stringify(errors));
    if (errors.length) process.exitCode = 1;
  } finally {
    await context.close();
  }
}
(async () => {
  const browser = await chromium.launch();
  try {
    for (const width of [390, 1440])
      for (const theme of ['light', 'dark'])
        for (const route of [
          'projects',
          'projects/1',
          'tasks',
          'team',
          'dashboard',
          'incidentes',
          'capacity',
          'settings',
        ])
          await check(browser, route, width, theme);
    for (const width of [390, 1440])
      for (const theme of ['light', 'dark'])
        for (const route of ['tasks', 'dashboard', 'capacity', 'settings'])
          await check(browser, route, width, theme, true);
  } finally {
    await browser.close();
  }
})().catch((e) => {
  console.error(e);
  process.exitCode = 1;
});
