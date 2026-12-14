<script setup lang="ts">
import { Button } from '@/components/ui/button'
defineProps<{ code: string }>()
defineEmits(['done'])
</script>
<template>
  <article class="auth-form stack">
    <h1>保存恢复码</h1>
    <p>忘记密码时，这是你找回账号的凭据。仅显示一次，请保存在安全的地方。</p>
    <code class="box break-all select-all">{{ code }}</code
    ><Button @click="$emit('done')">已保存，前往登录</Button>
  </article>
</template>
