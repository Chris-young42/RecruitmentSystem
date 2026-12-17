<script setup lang="ts">
import { computed, ref, watch, onBeforeUnmount, nextTick } from 'vue';
import { useRouter } from 'vue-router';
import {
  CircleCheck,
  CircleAlert,
  LoaderCircle,
  Menu,
  X,
  UserRound,
  BriefcaseBusiness,
  Files,
  Send,
  Users,
  ChartColumn,
  ShieldCheck,
  Cpu,
  SlidersHorizontal,
  History,
  Building2,
} from 'lucide-vue-next';
import { Button } from '@/components/ui/button';
import { account, api, notice, failure, routeHome } from './api';
import Modal from './Modal.vue';
const store = account(),
  router = useRouter();
const tray = ref(false),
  warning = ref(false),
  scrolled = ref(false);
const symbols: Record<string, any> = {
  '/': BriefcaseBusiness,
  '/resumes': Files,
  '/applications': Send,
  '/employer': BriefcaseBusiness,
  '/candidates': Users,
  '/admin/metrics': ChartColumn,
  '/admin/reviews': ShieldCheck,
  '/admin/models': Cpu,
  '/admin/rules': SlidersHorizontal,
  '/admin/logs': History,
};
const links = computed(() =>
  store.user?.role === 'ADMIN'
    ? [
        ['概览', '/admin/metrics'],
        ['审核', '/admin/reviews'],
        ['模型配置', '/admin/models'],
        ['权重', '/admin/rules'],
        ['日志与反馈', '/admin/logs'],
      ]
    : store.user?.role === 'EMPLOYER'
      ? [
          ['岗位管理', '/employer'],
          ['候选人', '/candidates'],
          ['浏览岗位', '/'],
        ]
      : [
          ['寻找岗位', '/'],
          ['我的简历', '/resumes'],
          ['投递进度', '/applications'],
        ],
);
const menuToggle = ref<HTMLButtonElement>();
async function toggleMenu() {
  tray.value = !tray.value;
  await nextTick();
  if (tray.value) document.querySelector<HTMLElement>('#primary-menu a')?.focus();
}
function dismiss() {
  if (!tray.value) return;
  tray.value = false;
  menuToggle.value?.focus();
}
const routing = ref(false);
let routeTimer = 0;
router.beforeEach(() => {
  window.clearTimeout(routeTimer);
  routeTimer = window.setTimeout(() => (routing.value = true), 180);
});
function finish() {
  window.clearTimeout(routeTimer);
  routing.value = false;
  tray.value = false;
}
router.afterEach(finish);
router.onError(finish);
const inbox = computed(() =>
  store.user?.role === 'CANDIDATE'
    ? '/applications'
    : store.user?.role === 'EMPLOYER'
      ? '/candidates'
      : '',
);
async function countReviews() {
  const user = store.user;
  if (
    !user ||
    !inbox.value ||
    user.must_change ||
    document.hidden ||
    router.currentRoute.value.path === inbox.value
  )
    return;
  try {
    const count = await api<number>('/applications/verification-count', 'get', undefined, true);
    if (store.user?.id === user.id && router.currentRoute.value.path !== inbox.value)
      store.reviewCount = count;
  } catch {
    /* The application page refreshes its own counts. */
  }
}
watch(
  () => store.user?.id,
  () => {
    store.reviewCount = 0;
    countReviews();
  },
  { immediate: true },
);
const reviewTimer = window.setInterval(countReviews, 30000);
document.addEventListener('visibilitychange', countReviews);
onBeforeUnmount(() => {
  window.clearInterval(reviewTimer);
  document.removeEventListener('visibilitychange', countReviews);
});
let last = 0;
window.addEventListener('scroll', () => (scrolled.value = window.scrollY > 10));
for (const name of ['keydown', 'pointerdown', 'input'])
  window.addEventListener(name, () => (last = Date.now()));
setInterval(async () => {
  const u = store.user,
    now = Date.now();
  if (!u || u.must_change) {
    warning.value = false;
    return;
  }
  const left = u.expiresAt - now;
  if (left <= 0) {
    await store.sync();
    if (!store.user) {
      store.user = u;
      window.dispatchEvent(new Event('expired'));
    }
    warning.value = false;
    return;
  }
  if (
    !document.hidden &&
    left < 300000 &&
    last > now - 60000 &&
    u.expiresAt < u.absoluteEnd &&
    !warning.value
  ) {
    last = 0;
    await store.renew();
  }
  warning.value = !!store.user && store.user.expiresAt - Date.now() < 120000;
}, 10000);
</script>
<template>
  <a class="skip-main" href="#main-content">跳到正文</a>
  <header
    :class="{ scrolled }"
    @keydown.esc="dismiss"
    @focusout="
      $event.relatedTarget &&
      !($event.currentTarget as HTMLElement).contains($event.relatedTarget as Node) &&
      (tray = false)
    "
  >
    <div v-if="routing" role="status" class="routing">
      <LoaderCircle class="animate-spin" :size="16" />正在打开…
    </div>
    <div class="wrap topbar">
      <RouterLink class="brand" :to="routeHome(store.user)" aria-label="简遇首页"
        ><svg width="32" height="32" viewBox="0 0 32 32" fill="none">
          <path
            fill="currentColor"
            d="M5 4h13a9 9 0 0 1 4.1 17L28 28h-8l-9-11h7a4 4 0 1 0 0-8H5z"
          />
          <path fill="#0071e3" d="M5 12h6v16H5z" /></svg
        >简遇</RouterLink
      >
      <nav id="primary-menu" :class="{ show: tray }" aria-label="主导航">
        <RouterLink v-for="l in links" :key="l[1]" :to="l[1]" @click="tray = false"
          ><component :is="symbols[l[1]]" :size="16" />{{ l[0]
          }}<span
            v-if="l[1] === inbox && store.reviewCount"
            class="inbox-count"
            :title="inbox === '/applications' ? '待补充的投递' : '待复核的投递'"
            >{{ store.reviewCount }}</span
          ></RouterLink
        >
      </nav>
      <div class="flex items-center gap-4 ml-auto">
        <template v-if="!store.user"
          ><RouterLink class="employer-link" to="/auth?employer=1"
            ><Building2 :size="16" />企业招聘</RouterLink
          ><RouterLink class="login" to="/auth">登录</RouterLink></template
        >
        <RouterLink v-else to="/account" class="profile-link" title="账户与安全"
          ><UserRound :size="17" /><span class="max-w-28 truncate">{{
            store.user.username
          }}</span></RouterLink
        >
        <button
          ref="menuToggle"
          aria-controls="primary-menu"
          class="navtoggle"
          @click="toggleMenu"
          aria-label="菜单"
          :aria-expanded="tray"
        >
          <X v-if="tray" /><Menu v-else /><span
            v-if="!tray && store.reviewCount"
            class="inbox-count"
            >{{ store.reviewCount }}</span
          >
        </button>
      </div>
    </div>
  </header>
  <button v-if="tray" class="menu-shade md:hidden!" aria-label="收起菜单" @click="dismiss"></button>
  <main id="main-content" tabindex="-1">
    <RouterView v-slot="{ Component, route }"
      ><component :is="Component" :key="route.path.startsWith('/admin') ? route.path : undefined"
    /></RouterView>
  </main>
  <div class="toast" :class="{ bad: failure }" v-if="notice" :role="failure ? 'alert' : 'status'">
    <CircleAlert v-if="failure" :size="19" /><CircleCheck v-else :size="19" /><span>{{
      notice
    }}</span>
    <button type="button" aria-label="关闭提示" @click="notice = ''"><X :size="16" /></button>
  </div>
  <Modal v-if="warning && store.user" title="登录即将到期" @close="warning = false"
    ><p>请保存正在编辑的内容。</p>
    <Button
      v-if="store.user.expiresAt < store.user.absoluteEnd"
      @click="
        store.renew();
        warning = false;
      "
      >继续使用</Button
    ></Modal
  >
</template>

<style scoped>
.inbox-count {
  display: inline-grid;
  place-items: center;
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  background: #0066cc;
  color: white;
  font-size: 11px;
  line-height: 1;
  border-radius: 20px;
}
.navtoggle {
  position: relative;
}
.navtoggle .inbox-count {
  position: absolute;
  top: 0;
  right: -8px;
}
</style>
