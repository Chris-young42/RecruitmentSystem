import { createApp } from 'vue';
import { createRouter, createWebHistory } from 'vue-router';
import { createPinia } from 'pinia';
import { account, notify, problem, routeHome } from './api';
import App from './App.vue';
import Home from './Home.vue';
import './style.css';
import './surfaces.css';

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
    { path: '/candidates', component: () => import('./Applications.vue'), meta: { role: 'EMPLOYER' } },
    { path: '/admin/:tab', component: () => import('./Admin.vue'), meta: { role: 'ADMIN' } },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
  scrollBehavior: (to, from, saved) =>
    saved ||
    (to.matched[0]?.components?.default === Home && from.matched[0]?.components?.default === Home
      ? false
      : { top: 0 }),
});
const app = createApp(App).use(createPinia());
const session = account();
router.beforeEach((to) => {
  const u = session.user;
  if (!u && (to.meta.secure || to.meta.role)) return { path: '/auth', query: { next: to.fullPath } };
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
