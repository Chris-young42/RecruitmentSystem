<script setup lang="ts">
import { passwordIssue } from './ux';
import { computed, ref, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { Eye, EyeOff, ArrowRight } from 'lucide-vue-next';
import { Input } from '@/components/ui/input';
import { Button } from '@/components/ui/button';
import { account, post, routeHome, problem } from './api';
import Recovery from './Recovery.vue';
const route = useRoute(),
  router = useRouter(),
  store = account();
const mode = ref('login'),
  username = ref(''),
  password = ref(''),
  confirm = ref(''),
  recovery = ref(''),
  code = ref('');
const busy = ref(false),
  error = ref(''),
  visible = ref(false);
const role = ref(route.query.employer ? 'EMPLOYER' : 'CANDIDATE');
watch(
  () => route.query.employer,
  (flag) => {
    role.value = flag ? 'EMPLOYER' : 'CANDIDATE';
  },
);
const issue = computed(() =>
  mode.value === 'login' ? '' : passwordIssue(password.value, confirm.value),
);
const title = computed(() =>
  mode.value === 'login' ? '登录简遇' : mode.value === 'register' ? '创建账号' : '重置密码',
);
function change(which: string) {
  mode.value = which;
  password.value = confirm.value = recovery.value = error.value = code.value = '';
  visible.value = false;
}
async function submit() {
  if (busy.value) return;
  if (issue.value) return;
  busy.value = true;
  error.value = '';
  try {
    const result = await post('/auth/' + mode.value, {
      username: username.value,
      password: password.value,
      confirm: confirm.value,
      role: role.value,
      recovery: recovery.value,
    });
    if (mode.value === 'login') {
      store.user = result;
      store.changed();
      const next = String(route.query.next || '');
      await router.replace(
        !result.must_change &&
          /^\/(jobs\/\d+|resumes|applications|account|candidates|employer|admin\/(metrics|reviews|models|rules|logs))(\?[^#]*)?$/.test(
            next,
          )
          ? next
          : routeHome(result),
      );
    } else {
      code.value = result.recovery;
      password.value = confirm.value = recovery.value = '';
    }
  } catch (e) {
    error.value = problem(e);
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <div class="account-page">
    <div v-if="!code" class="auth-story">
      <img src="./assets/plane.svg" alt="" />
      <h2>{{ role === 'EMPLOYER' ? '发现合适的人才' : '让每段经历都有依据' }}</h2>
      <p>
        {{
          role === 'EMPLOYER'
            ? '创建岗位画像，核对候选人的匹配依据，跟进每次面试。'
            : '从校对第一份简历到跟进面试，在简遇查看每一次投递的进展。'
        }}
      </p>
    </div>
    <Recovery v-if="code" :code="code" @done="change('login')" />
    <form v-else @input="error = ''" @submit.prevent="submit" class="auth-form stack">
      <h1>{{ title }}</h1>
      <p class="muted text-center">
        {{
          mode === 'login'
            ? '使用本站账号继续'
            : mode === 'register'
              ? '无需手机或邮箱，注册后请保存恢复码'
              : '使用注册时保存的一次性恢复码'
        }}
      </p>
      <div v-if="mode === 'register'" class="seg">
        <button
          type="button"
          v-for="r in ['CANDIDATE', 'EMPLOYER']"
          :key="r"
          :aria-pressed="role === r"
          :class="{ active: role === r }"
          @click="role = r"
        >
          {{ r === 'EMPLOYER' ? '企业招聘' : '求职者' }}
        </button>
      </div>
      <label
        >用户名<Input
          v-model="username"
          autocomplete="username"
          required
          maxlength="32"
          placeholder="4–32 位字母、数字或下划线"
      /></label>
      <label v-if="mode === 'password/reset'"
        >恢复码<Input v-model="recovery" type="password" required autocomplete="off"
      /></label>
      <label
        >{{ mode === 'password/reset' ? '新密码' : '密码' }}
        <div class="relative">
          <Input
            v-model="password"
            :type="visible ? 'text' : 'password'"
            class="pr-12"
            required
            :placeholder="mode === 'login' ? '输入密码' : '至少 12 个字符'"
            :autocomplete="mode === 'login' ? 'current-password' : 'new-password'"
          /><button
            class="absolute right-0 inset-y-0 px-4"
            type="button"
            aria-label="显示或隐藏密码"
            @click="visible = !visible"
          >
            <EyeOff v-if="visible" :size="18" /><Eye v-else :size="18" />
          </button></div
      ></label>
      <label v-if="mode !== 'login'"
        >确认密码<Input type="password" v-model="confirm" required autocomplete="new-password"
      /></label>
      <p v-if="issue && (confirm || password.length >= 12)" class="danger" role="status">
        {{ issue }}
      </p>
      <p v-if="error" class="danger" role="alert">{{ error }}</p>
      <Button :disabled="busy || !!issue">{{ busy ? '处理中…' : title }} <ArrowRight /></Button>
      <div class="row">
        <button
          type="button"
          class="link"
          v-if="mode === 'login'"
          @click="change('password/reset')"
        >
          忘记密码？
        </button>
        <button type="button" class="link" @click="change(mode === 'login' ? 'register' : 'login')">
          {{ mode === 'login' ? '注册新账号' : '返回登录' }}
        </button>
      </div>
    </form>
  </div>
</template>
