<script setup lang="ts">
import { UsersRound, ArrowRight, ChevronRight } from 'lucide-vue-next';
import type { Row } from './api';
import type { recruitmentStages } from './worklist';

defineProps<{
  roleName: string;
  version: number;
  progress: ReturnType<typeof recruitmentStages>;
  selected: string;
  first?: Row;
}>();
defineEmits<{ filter: [key: string]; start: [application: Row] }>();
</script>
<template>
  <section class="panel recruitment-board" aria-label="本版岗位招聘进度">
    <div class="board-title">
      <span class="icon"><UsersRound :size="23" /></span>
      <div>
        <h2>
          {{ roleName }} <span>V{{ version }}</span>
        </h2>
        <p>此版本共 {{ progress.total }} 份投递 · 按当前进度统计</p>
      </div>
    </div>
    <div class="board-share" aria-hidden="true">
      <i
        v-for="stage in progress.items.filter((item) => item.count)"
        :key="stage.key"
        :data-stage="stage.key"
        :style="{ flexGrow: stage.count }"
      />
    </div>
    <div class="board-stages">
      <button
        v-for="item in progress.items"
        :key="item.key"
        :aria-pressed="item.key === selected"
        :disabled="!item.count && item.key !== selected"
        @click="$emit('filter', selected === item.key ? '' : item.key)"
      >
        <i :data-stage="item.key" />{{ item.label }}<b>{{ item.count }}</b>
        <ChevronRight class="chev" :size="15" />
      </button>
    </div>
    <div class="board-footer">
      <div>
        <h3>查看候选人</h3>
        <p>在左侧选择一份投递，查看匹配依据与流程记录。</p>
      </div>
      <button v-if="first" class="with-icon link" @click="$emit('start', first)">
        查看本页首份<ArrowRight :size="16" />
      </button>
      <button v-else class="link" @click="$emit('filter', '')">清除筛选</button>
    </div>
  </section>
</template>
<style scoped>
.workspace .recruitment-board {
  padding: 28px;
  align-self: start;
}
.board-title,
.board-footer {
  display: flex;
  align-items: center;
  gap: 14px;
}
.board-title h2 {
  font-size: 20px;
  overflow-wrap: anywhere;
  line-height: 1.55;
}
.board-title h2 span {
  font-size: 13px;
  font-weight: 500;
  color: var(--blue);
  background: #eaf3ff;
  padding: 3px 8px;
  border-radius: 8px;
  vertical-align: middle;
  white-space: nowrap;
}
.board-title p,
.board-footer p {
  margin-top: 4px;
  font-size: 14px;
  color: var(--muted);
}
.board-share {
  display: flex;
  margin: 24px 0 16px;
  gap: 3px;
  height: 10px;
  overflow: hidden;
  border-radius: 9px;
  background: #eff3fa;
}
i[data-stage] {
  background: #2885f5;
}
i[data-stage='SCREENED'] {
  background: #635ddb;
}
i[data-stage='SCHEDULED'] {
  background: #009eb1;
}
i[data-stage='PASSED'] {
  background: #48b58f;
}
i[data-stage='HIRED'] {
  background: #008260;
}
i[data-stage='CLOSED'] {
  background: #b4c0d0;
}
.board-stages {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 7px 14px;
}
.board-stages button {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 13px 15px;
  border-radius: 12px;
  background: #f6f8fc;
  font-size: 14px;
  border: 1px solid transparent;
}
.board-stages i {
  width: 9px;
  height: 9px;
  border-radius: 50%;
}
.board-stages b {
  margin-left: auto;
  font-size: 18px;
}
.board-stages button:disabled {
  opacity: 1;
  color: #657288;
}
.board-stages button:disabled svg {
  visibility: hidden;
}
.board-stages button:enabled:hover,
.board-stages button[aria-pressed='true'] {
  color: var(--blue);
  border-color: #bfdbff;
  background: #ecf5ff;
}
.board-footer {
  border-top: 1px solid var(--line);
  margin-top: 24px;
  padding-top: 22px;
  justify-content: space-between;
  flex-wrap: wrap;
}
.board-footer h3 {
  font-size: 16px;
}
.board-footer button {
  font-size: 14px;
  min-height: 36px;
}
</style>
