<script setup lang="ts">
import { computed } from 'vue';
import { ChevronDown, Check } from 'lucide-vue-next';
import { labels, time, type Row } from './api';
const props = defineProps<{ status: string; events: Row[] }>();
const stages = ['APPLIED', 'SCREENED', 'SCHEDULED', 'PASSED', 'HIRED'];
const current = computed(() => stages.indexOf(props.status));
const reached = computed(() =>
  current.value >= 0
    ? current.value
    : Math.max(0, ...props.events.map((e) => stages.indexOf(e.to_status))),
);
const visible = computed(() =>
  current.value >= 0 ? stages : [...stages.slice(0, reached.value + 1), props.status],
);
</script>
<template>
  <details class="timeline">
    <summary>
      <span class="row"
        ><strong>流程记录 · {{ labels[status] }}</strong
        ><ChevronDown :size="16"
      /></span>
      <span class="steps-line">
        <span
          v-for="(key, i) in visible"
          :key="key"
          :class="{
            reached: i <= reached,
            now: key === status,
            ended: key === status && current < 0,
          }"
          :aria-current="key === status ? 'step' : undefined"
        >
          <i
            ><Check
              v-if="i < reached || status === 'HIRED' || (current < 0 && i === reached)"
              :size="11" /></i
          >{{ labels[key] }}
        </span>
      </span>
    </summary>
    <div class="event" v-for="e in events" :key="e.to_status">
      <div class="row">
        <b>{{ labels[e.to_status] }}</b
        ><time>{{ time(e.occurred_at) }}</time>
      </div>
      <p class="pre" v-if="e.note">{{ e.note }}</p>
    </div>
  </details>
</template>
<style scoped>
.panel details.timeline {
  padding: 14px 16px;
  background: #f6f8fc;
}
.timeline summary {
  display: block;
  list-style: none;
  font-size: 13px;
}
.timeline summary::-webkit-details-marker {
  display: none;
}
.timeline[open] .row svg {
  transform: rotate(180deg);
}
.steps-line {
  display: flex;
  margin: 14px -9px 0;
}
.steps-line > span {
  display: grid;
  flex: 1;
  justify-items: center;
  gap: 6px;
  position: relative;
  font-size: 12px;
  color: #627088;
  line-height: 1.35;
  text-align: center;
}
.steps-line i {
  border-radius: 100%;
  width: 15px;
  height: 15px;
  background: #dbe3ee;
  color: white;
  display: grid;
  place-items: center;
  position: relative;
  z-index: 1;
  box-shadow: 0 0 0 3px #f6f8fc;
}
.steps-line > span + span:before {
  content: '';
  position: absolute;
  top: 7px;
  right: 50%;
  width: 100%;
  height: 2px;
  background: #dbe3ee;
}
.steps-line > span.reached:before,
.reached i {
  background: #1671d7;
}
.steps-line .now {
  color: #075bb9;
  font-weight: 600;
}
.now i {
  box-shadow: 0 0 0 4px #dcecff;
}
.steps-line .ended {
  color: #974218;
}
.ended i {
  background: #bb5d28;
  box-shadow: 0 0 0 4px #ffeadb;
}
.event {
  border-top: 1px solid var(--line);
  margin-top: 12px;
  padding-top: 12px;
  font-size: 13px;
}
time {
  font-size: 12px;
  color: var(--muted);
}
</style>
