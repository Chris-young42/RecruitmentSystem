<script setup lang="ts">
import { Dialog, DialogContent, DialogTitle, DialogDescription } from '@/components/ui/dialog'
defineProps<{ title: string; subtitle?: string; wide?: boolean }>()
const emit = defineEmits(['close'])
</script>
<template>
  <Dialog :open="true" @update:open="(v) => !v && emit('close')"
    ><DialogContent :class="['panel modal', wide ? 'sm:max-w-3xl' : 'sm:max-w-lg']">
      <div>
        <DialogTitle class="text-xl font-semibold pr-8">{{ title }}</DialogTitle
        ><DialogDescription :class="subtitle ? 'muted mt-2' : 'sr-only'">{{
          subtitle || title
        }}</DialogDescription>
      </div>
      <slot /> </DialogContent
  ></Dialog>
</template>
