<script setup lang="ts">
import { passwordIssue } from './ux';
import { onMounted, ref, computed } from 'vue';
import { useRouter } from 'vue-router';
import { account, api, post, time } from './api';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { ShieldCheck, KeyRound, LogIn, LogOut, RefreshCw } from 'lucide-vue-next';
import Recovery from './Recovery.vue';
const store = account(),
  router = useRouter(),
  current = ref(''),
  password = ref(''),
  confirm = ref(''),
  code = ref(''),
  rotate = ref(false);
const issue = computed(() => (rotate.value ? '' : passwordIssue(password.value, confirm.value)));
const busy = ref(false);
interface AccountEvent {
  action: string;
  occurredAt: string;
}
const recent = ref<AccountEvent[]>([]);
const loading = ref(false),
  failed = ref(false);
const showActivity = computed(() => !!store.user && !store.user.must_change && !code.value);
const roles = { CANDIDATE: '求职者', EMPLOYER: '企业招聘人员', ADMIN: '平台管理员' };
async function readActivity() {
  if (!showActivity.value || loading.value) return;
  loading.value = true;
  failed.value = false;
  try {
    recent.value = await api<AccountEvent[]>('/me/activity');
  } catch {
    failed.value = true;
  } finally {
    loading.value = false;
  }
}
onMounted(readActivity);
async function submit() {
  if (busy.value || issue.value) return;
  busy.value = true;
  try {
    const result = await post(rotate.value ? '/auth/recovery/rotate' : '/auth/password/change', {
      current: current.value,
      password: password.value,
      confirm: confirm.value,
    });
    current.value = password.value = confirm.value = '';
    store.user = null;
    store.changed();
    code.value = result.recovery;
  } finally {
    busy.value = false;
  }
}
async function logout(all: boolean) {
  if (busy.value) return;
  busy.value = true;
  try {
    await post(all ? '/auth/logout-all' : '/auth/logout');
    store.user = null;
    store.changed();
    await router.replace('/auth');
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <div class="account-page" :class="{ 'with-activity': showActivity }">
    <Recovery v-if="code" :code="code" @done="router.replace('/auth')" />
    <form v-else-if="store.user" class="auth-form stack" @submit.prevent="submit">
      <h1>{{ store.user.must_change ? '设置新密码' : '账户与安全' }}</h1>
      <p class="muted text-center">
        {{ store.user.username }} ·
        {{ store.user.must_change ? '首次登录请先更换初始密码' : '修改后需要重新登录' }}
      </p>
      <div v-if="!store.user.must_change" class="seg">
        <button
          type="button"
          :disabled="busy"
          :aria-pressed="!rotate"
          :class="{ active: !rotate }"
          @click="rotate = false"
        >
          修改密码</button
        ><button
          type="button"
          :disabled="busy"
          :aria-pressed="rotate"
          :class="{ active: rotate }"
          @click="rotate = true"
        >
          换发恢复码
        </button>
      </div>
      <p class="muted" v-if="rotate">换发后旧恢复码立即失效，你需要保存新码并重新登录。</p>
      <label
        >当前密码<Input v-model="current" type="password" autocomplete="current-password" required
      /></label>
      <template v-if="!rotate"
        ><label
          >新密码<Input
            v-model="password"
            type="password"
            autocomplete="new-password"
            placeholder="至少 12 个字符"
            required /></label
        ><label
          >确认新密码<Input
            v-model="confirm"
            type="password"
            autocomplete="new-password"
            required /></label
      ></template>
      <p v-if="issue && (confirm || password.length >= 12)" class="danger" role="status">
        {{ issue }}
      </p>
      <Button :disabled="busy || !!issue">{{
        busy ? '处理中…' : rotate ? '换发恢复码' : '保存新密码'
      }}</Button>
      <div class="row">
        <button type="button" :disabled="busy" class="link" @click="logout(false)">退出登录</button
        ><button
          type="button"
          :disabled="busy"
          v-if="!store.user.must_change"
          class="link"
          @click="logout(true)"
        >
          退出全部设备
        </button>
      </div>
    </form>
    <aside v-if="showActivity && store.user" class="activity-card" aria-label="账户活动">
      <div class="profile-heading">
        <span class="icon"><ShieldCheck :size="26" /></span>
        <div>
          <h2>{{ store.user.username }}</h2>
          <p class="muted">{{ roles[store.user.role] }}</p>
        </div>
      </div>
      <div class="row">
        <h3>近期安全活动</h3>
        <button
          type="button"
          class="link with-icon"
          :disabled="loading || busy"
          @click="readActivity"
        >
          <RefreshCw :size="14" :class="{ 'animate-spin': loading }" />刷新
        </button>
      </div>
      <p v-if="failed" role="status">暂时无法读取活动，请稍后刷新。</p>
      <ul v-else-if="recent.length" :aria-busy="loading">
        <li v-for="(event, index) in recent" :key="index">
          <component
            :is="
              event.action === '登录' ? LogIn : event.action.startsWith('退出') ? LogOut : KeyRound
            "
            :size="17"
            aria-hidden="true"
          />
          <span>{{ event.action }}</span>
          <time :datetime="event.occurredAt">{{ time(event.occurredAt) }}</time>
        </li>
      </ul>
      <p v-else class="muted" role="status">{{ loading ? '正在读取活动…' : '暂无安全活动记录' }}</p>
      <section>
        <h3 class="with-icon"><KeyRound :size="16" />恢复码保管</h3>
        <p>忘记密码时，可使用一次性恢复码找回账户。请单独保存，切勿分享给他人。</p>
        <p>发现陌生操作时，请及时修改密码。这会让所有设备重新登录。</p>
      </section>
    </aside>
  </div>
</template>

<style scoped>
.account-page.with-activity {
  gap: clamp(28px, 5vw, 76px);
  padding-block: clamp(24px, 5vh, 64px);
}
.activity-card {
  width: min(402px, 100%);
  padding: 28px;
  min-width: 0;
  background: rgb(255 255 255 / 76%);
  border: 1px solid #fff;
  border-radius: 26px;
  box-shadow: 0 12px 40px #3959920c;
}
.profile-heading {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 28px;
}
.profile-heading > div {
  min-width: 0;
}
.profile-heading h2 {
  font-size: 21px;
  overflow-wrap: anywhere;
  letter-spacing: -0.02em;
}
.profile-heading .icon {
  margin: 0;
  flex-shrink: 0;
}
.activity-card h3 {
  font-size: 16px;
  letter-spacing: -0.01em;
}
.activity-card .link {
  font-size: 13px;
}
.activity-card li {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 14px;
  padding-block: 13px;
  border-bottom: 1px solid #70859a22;
}
.activity-card li svg {
  color: #2469ac;
  flex-shrink: 0;
}
.activity-card time {
  margin-left: auto;
  font-size: 13px;
  color: #596572;
  font-variant-numeric: tabular-nums;
  text-align: right;
}
.activity-card section {
  margin-top: 22px;
  padding: 17px 18px;
  background: #edf5ff;
  border-radius: 17px;
  color: #235888;
}
.activity-card section p {
  font-size: 13px;
  line-height: 1.75;
  color: #435d79;
  margin-top: 8px;
}
@media (max-width: 900px) {
  .account-page.with-activity {
    flex-direction: column;
    gap: 18px;
  }
  .activity-card {
    width: min(458px, 100%);
    padding: 22px 20px;
  }
  .profile-heading {
    margin-bottom: 20px;
  }
}
</style>
