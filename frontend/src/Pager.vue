<script setup lang="ts">
import { computed, ref } from 'vue';
import { ChevronLeft, ChevronRight } from 'lucide-vue-next';
import { pageNumbers, type PageInfo } from './pages';
const props = defineProps<{ data: PageInfo; busy?: boolean; label: string }>();
const emit = defineEmits<{ change: [page: number, size: number] }>();
const root = ref<HTMLElement>();
const last = computed(() => Math.max(1, Math.ceil(props.data.total / props.data.size)));
const numbers = computed(() => pageNumbers(props.data.page, last.value));
function turn(page: number, size = props.data.size) {
  if (
    props.busy ||
    page < 1 ||
    page > last.value ||
    (page === props.data.page && size === props.data.size)
  )
    return;
  const top = root.value?.closest<HTMLElement>('[data-page-top]');
  if (top && top.getBoundingClientRect().top < 60) top.scrollIntoView({ block: 'start' });
  emit('change', page, size);
}
</script>
<template>
  <div
    role="navigation"
    ref="root"
    v-if="data.total && (data.total > 5 || data.size !== 10)"
    class="pager"
    :aria-label="label + '分页'"
    :aria-busy="busy"
  >
    <div class="pager-body">
      <div class="summary">
        <span role="status">共 {{ data.total }} 条</span>
        <select
          aria-label="每页条数"
          :value="data.size"
          :disabled="busy"
          @change="turn(1, Number(($event.target as HTMLSelectElement).value))"
        >
          <option v-for="n in [5, 10, 20, 50]" :key="n" :value="n">{{ n }} 条 / 页</option>
        </select>
      </div>
      <div class="pager-steps">
        <button
          type="button"
          aria-label="上一页"
          :disabled="busy || data.page <= 1"
          @click="turn(data.page - 1)"
        >
          <ChevronLeft :size="16" />
        </button>
        <template v-for="(n, i) in numbers" :key="i">
          <button
            v-if="n"
            type="button"
            class="digit"
            :aria-label="'第 ' + n + ' 页'"
            :aria-current="data.page === n ? 'page' : undefined"
            :disabled="busy"
            @click="turn(n)"
          >
            {{ n }}
          </button>
          <span class="digit dots" v-else>…</span>
        </template>
        <label class="jump"
          ><input
            type="number"
            inputmode="numeric"
            min="1"
            :max="last"
            aria-label="跳转页码"
            :disabled="busy"
            :value="data.page"
            @keydown.enter.prevent="($event.target as HTMLInputElement).blur()"
            @change="
              (event) => {
                const box = event.target as HTMLInputElement;
                const n = Number(box.value);
                box.value = String(data.page);
                if (Number.isInteger(n)) turn(n);
              }
            "
          />
          / {{ last }}</label
        >
        <button
          type="button"
          aria-label="下一页"
          :disabled="busy || data.page >= last"
          @click="turn(data.page + 1)"
        >
          <ChevronRight :size="16" />
        </button>
      </div>
    </div>
  </div>
</template>
<style scoped>
.pager {
  display: block;
  width: 100%;
  container-type: inline-size;
  font-size: 13px;
  font-variant-numeric: tabular-nums;
  color: #586b84;
}
.pager-body,
.summary,
.pager-steps {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}
.pager-body {
  justify-content: space-between;
  gap: 10px;
  padding-block: 6px;
}
.summary {
  gap: 10px;
}
.pager button,
.pager select,
.pager input[type='number'] {
  font: inherit;
  min-height: 34px;
  width: auto;
  padding: 0 8px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 34px;
  background: #fff;
  border: 1px solid #dfe6f0;
  border-radius: 10px;
  color: #29425e;
  transition: background 0.15s;
}
.pager button:hover:not(:disabled),
.pager select:hover {
  background: #edf5ff;
  border-color: #aecff9;
  color: #025ebe;
}
.pager button[aria-current='page'] {
  background: #076cda;
  color: #fff;
  border-color: #076cda;
  font-weight: 600;
}
.pager button:disabled {
  opacity: 0.48;
  cursor: default;
}
.pager .dots {
  padding: 0 2px;
}
.pager .jump {
  display: none;
}
.pager input[type='number'] {
  width: 3.3em;
  padding: 0 2px;
  text-align: center;
  appearance: textfield;
}
.pager input::-webkit-inner-spin-button,
.pager input::-webkit-outer-spin-button {
  appearance: none;
}
@container (max-width:540px) {
  .pager .digit {
    display: none;
  }
  .pager .jump {
    display: flex;
    gap: 5px;
    align-items: center;
    white-space: nowrap;
    font-size: 13px;
  }
  .pager-body {
    gap: 8px;
  }
  .pager-steps,
  .summary {
    gap: 5px;
  }
  .pager select {
    padding-inline: 4px;
  }
}
@container (max-width:315px) {
  .pager-body {
    justify-content: center;
  }
  .summary {
    width: 100%;
    justify-content: space-between;
  }
}
</style>
