<script setup lang="ts">
import { X } from 'lucide-vue-next';
import {
  Dialog,
  DialogClose,
  DialogContent,
  DialogTitle,
  DialogDescription,
} from '@/components/ui/dialog';
defineProps<{ title: string; subtitle?: string; wide?: boolean; detail?: boolean }>();
const emit = defineEmits(['close']);
</script>
<template>
  <Dialog :open="true" @update:open="(v) => !v && emit('close')"
    ><DialogContent
      :show-close-button="false"
      :class="['panel modal', { detail }, wide ? 'sm:max-w-3xl' : 'sm:max-w-lg']"
    >
      <div class="dialog-heading">
        <DialogTitle class="text-xl font-semibold pr-8">{{ title }}</DialogTitle><DialogDescription
          :class="subtitle ? 'muted mt-2' : 'sr-only'"
          >{{ subtitle || title }}</DialogDescription
        >
        <DialogClose aria-label="关闭弹窗" class="close-dialog"><X :size="17" /></DialogClose>
      </div>
      <slot /> </DialogContent
  ></Dialog>
</template>
