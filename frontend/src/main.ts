import { createApp } from 'vue';
import { createRouter, createWebHistory } from 'vue-router';
import { createPinia } from 'pinia';
import { account, notify, problem, routeHome } from './api';
import App from './App.vue';
import Home from './Home.vue';
import './style.css';
import './surfaces.css';
import './interaction.css';
import './worklist.css';

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', component: Home },
    { path: '/jobs/:id', component: Home },
    { path: '/auth', component: () => import('./Auth.vue') },
    { path: '/account', component: () => import('./Account.vue'), meta: { secure: true } },
    { path: '/resumes', component: () => import('./Resumes.vue'), meta: { role: 'CANDIDATE' } },
    {
      path: '/applications',
      component: () => import('./Applications.vue'),
      meta: { role: 'CANDIDATE' },
    },
    { path: '/employer', component: () => import('./Employer.vue'), meta: { role: 'EMPLOYER' } },
    {
      path: '/candidates',
      component: () => import('./Applications.vue'),
      meta: { role: 'EMPLOYER' },
    },
    { path: '/admin/:tab', component: () => import('./Admin.vue'), meta: { role: 'ADMIN' } },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
  scrollBehavior: (to, from, saved) =>
    saved ||
    (to.matched[0]?.components?.default === Home && from.matched[0]?.components?.default === Home
      ? false
      : { top: 0 }),
});
const titles: Record<string, string> = {
  '/': '寻找岗位',
  '/auth': '登录与注册',
  '/account': '账户与安全',
  '/resumes': '我的简历',
  '/applications': '投递进度',
  '/employer': '岗位管理',
  '/candidates': '候选人',
  '/admin/metrics': '招聘概览',
  '/admin/reviews': '审核中心',
  '/admin/models': '模型配置',
  '/admin/logs': '日志与反馈',
  '/admin/rules': '匹配权重',
};
router.afterEach((to, from, failure) => {
  if (failure) return;
  document.title = (titles[to.path] || (to.params.id ? '岗位详情' : '工作台')) + ' · 简遇';
  if (from.path !== to.path && !from.params.id && !to.params.id && from.matched.length)
    document.getElementById('main-content')?.focus({ preventScroll: true });
});
const app = createApp(App).use(createPinia());
const session = account();
router.beforeEach((to) => {
  if (to.params.tab && !titles[to.path]) return '/admin/metrics';
  const u = session.user;
  if (!u && (to.meta.secure || to.meta.role))
    return { path: '/auth', query: { next: to.fullPath } };
  if (
    u &&
    (to.path === '/auth' ||
      (u.must_change && to.path !== '/account') ||
      (to.meta.role && to.meta.role !== u.role))
  )
    return routeHome(u);
});
window.addEventListener('expired', () => {
  if (session.user) {
    session.user = null;
    notify('登录已过期，请重新登录', true);
    router.replace({ path: '/auth', query: { next: router.currentRoute.value.fullPath } });
  }
});
app.config.errorHandler = (e) => {
  notify(problem(e), true);
};
session.sync().then(() => {
  app.use(router).mount('#app');
});
