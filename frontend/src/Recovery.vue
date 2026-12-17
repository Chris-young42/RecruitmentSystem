<script setup lang="ts">
import { Button } from '@/components/ui/button';
import { ref } from 'vue';
import { Copy, Check } from 'lucide-vue-next';
const props = defineProps<{ code: string }>();
const copied = ref(false),
  failed = ref(false);
async function copyCode() {
  try {
    await navigator.clipboard.writeText(props.code);
    copied.value = true;
    failed.value = false;
  } catch {
    failed.value = true;
  }
}
defineEmits(['done']);
</script>
<template>
  <article class="auth-form stack">
    <h1>保存恢复码</h1>
    <p>忘记密码时，这是你找回账号的凭据。仅显示一次，请保存在安全的地方。</p>
    <code class="box break-all select-all">{{ code }}</code><button
      type="button"
      class="link with-icon self-center"
      @click="copyCode"
    >
      <Check v-if="copied" /><Copy v-else />{{ copied ? '已复制恢复码' : '复制恢复码' }}
    </button>
    <p v-if="failed" class="muted" role="alert">请选中上方恢复码，手动复制。</p>
    <Button @click="$emit('done')">已保存，前往登录</Button>
  </article>
</template>
