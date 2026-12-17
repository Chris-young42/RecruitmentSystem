<script setup lang="ts">
import { passwordIssue } from './ux';
import { ref, computed } from 'vue';
import { useRouter } from 'vue-router';
import { account, post } from './api';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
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
async function submit() {
  if (busy.value || issue.value) return;
  busy.value = true;
  try {
    const result = await post(rotate.value ? '/auth/recovery/rotate' : '/auth/password/change', {
      current: current.value,
      password: password.value,
      confirm: confirm.value,
    });
    if (rotate.value) await post('/auth/logout');
    store.user = null;
    store.changed();
    code.value = result.recovery;
  } finally {
    busy.value = false;
  }
}
async function logout(all: boolean) {
  await post(all ? '/auth/logout-all' : '/auth/logout');
  store.user = null;
  store.changed();
  router.replace('/auth');
}
</script>
<template>
  <div class="account-page">
    <Recovery v-if="code" :code="code" @done="router.replace('/auth')" />
    <form v-else-if="store.user" class="auth-form stack" @submit.prevent="submit">
      <h1>{{ store.user.must_change ? '设置新密码' : '账户与安全' }}</h1>
      <p class="muted text-center">
        {{ store.user.username }} ·
        {{ store.user.must_change ? '首次登录请先更换初始密码' : '修改后需要重新登录' }}
      </p>
      <div v-if="!store.user.must_change" class="seg">
        <button type="button" :class="{ active: !rotate }" @click="rotate = false">修改密码</button
        ><button type="button" :class="{ active: rotate }" @click="rotate = true">
          换发恢复码
        </button>
      </div>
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
      <Button :disabled="busy || !!issue">{{ rotate ? '换发恢复码' : '保存新密码' }}</Button>
      <div class="row">
        <button type="button" class="link" @click="logout(false)">退出登录</button
        ><button type="button" v-if="!store.user.must_change" class="link" @click="logout(true)">
          退出全部设备
        </button>
      </div>
    </form>
  </div>
</template>
