<script setup lang="ts">
import HistoryPages from './HistoryPages.vue';
import { computed, defineAsyncComponent, ref, onBeforeUnmount } from 'vue';
import {
  Check,
  CircleAlert,
  ClipboardCheck,
  FileText,
  History,
  MessageSquarePlus,
  Paperclip,
  RotateCcw,
  Send,
  X,
} from 'lucide-vue-next';
import { Button } from '@/components/ui/button';
import Modal from './Modal.vue';
import { notify, post, problem, time, type Row } from './api';
const PdfView = defineAsyncComponent(() => import('./PdfView.vue'));
const props = defineProps<{ report: Row; employer?: boolean }>();
const emit = defineEmits<{ changed: []; editing: [value: boolean] }>();
const titles: Record<string, string> = {
  REQUEST: '请求补充',
  REPLY: '提交补充',
  PASS: '确认符合',
  FAIL: '确认不符合',
  REOPEN: '重新核实',
};
const hints: Record<string, string> = {
  REQUEST: '请写明需要核对的经历或证明材料，仅限与岗位能力有关的信息。',
  REPLY: '请说明真实经历或资格，可附一份已遮盖个人信息的证明材料。提交后由企业核实。',
  PASS: '请记录已核实的事实与依据。全部硬性条件满足后，系统会自动计算匹配度。',
  FAIL: '请说明不符合的具体原因。匹配报告将标记条件冲突，投递流程仍可独立处理。',
  REOPEN: '请说明重新核实的原因。原结论将失效，匹配报告会重新计算。',
};
const groups = computed(() => {
  const items: Row[] = props.report.details?.items || [];
  return items
    .filter((it) => it.dimension === -1 && (it.judgment === '待核实' || it.verificationId))
    .map((it) => {
      const log: Row[] = (props.report.verification || []).filter(
        (entry: Row) => entry.item_code === it.id && entry.requirement === it.requirement,
      );
      const last = log.at(-1);
      return { it, log, last, closed: ['PASS', 'FAIL'].includes(last?.action) };
    })
    .sort((a, b) => Number(a.closed) - Number(b.closed));
});
type Group = (typeof groups.value)[number];
const done = computed(() => groups.value.filter((g) => g.closed).length);
const remaining = computed(() => groups.value.length - done.value);
const requests = computed(() => groups.value.filter((g) => g.last?.action === 'REQUEST').length);
const message = computed(() => {
  if (!props.report.canVerify) return '投递已结束，核实记录仅供查阅。';
  if (!remaining.value) return '人工核实已完成。核实结果仅用于判断硬性条件。';
  if (props.employer) return '请逐项核对依据。信息不足时，可向求职者请求补充材料。';
  if (requests.value) return '企业有 ' + requests.value + ' 项补充请求，请逐项回复。';
  return '等待企业核实，你暂时无需操作。企业发起补充请求后可在这里回复。';
});
const form = ref<{ group: Group; action: string; note: string; file?: File; share: boolean }>();
const busy = ref(false),
  error = ref('');
function start(group: Group, action: string) {
  emit('editing', true);
  form.value = { group, action, note: '', share: false };
  error.value = '';
}
function cancel() {
  if (!busy.value) {
    form.value = undefined;
    emit('editing', false);
  }
}
function choose(e: Event) {
  const input = e.target as HTMLInputElement;
  const file = input.files?.[0];
  if (!form.value || !file) return;
  input.value = '';
  if (file.size === 0 || file.size > 4 * 1024 * 1024 || !/\.(pdf|png|jpe?g)$/i.test(file.name)) {
    error.value = '请选择 4 MB 以内的 PDF、PNG 或 JPEG';
    return;
  }
  error.value = '';
  form.value.file = file;
  form.value.share = false;
}
async function submit() {
  const f = form.value;
  if (!f || busy.value) return;
  busy.value = true;
  error.value = '';
  const body = new FormData();
  body.append('reportId', String(props.report.id));
  body.append('previousId', String(f.group.last?.id || 0));
  body.append('item', f.group.it.id);
  body.append('action', f.action);
  body.append('note', f.note.trim());
  if (f.file) {
    body.append('file', f.file);
    body.append('share', String(f.share));
  }
  try {
    const result = await post('/applications/' + props.report.application_id + '/verification', body);
    form.value = undefined;
    notify(
      result.taskId
        ? '已记录核实结果，正在重新匹配'
        : f.action === 'REQUEST'
          ? '已发送补充请求'
          : '已提交，等待企业核实',
    );
    emit('editing', false);
    emit('changed');
  } catch (e) {
    error.value = problem(e);
  } finally {
    busy.value = false;
  }
}
const proof = ref<{ pdf?: File; url?: string; name: string }>();
let controller: AbortController | undefined;
function closeProof() {
  controller?.abort();
  if (proof.value?.url) URL.revokeObjectURL(proof.value.url);
  proof.value = undefined;
}
onBeforeUnmount(closeProof);
async function showProof(entry: Row) {
  closeProof();
  const abort = new AbortController();
  controller = abort;
  const name = '证明材料 #' + entry.id;
  proof.value = { name };
  try {
    const response = await fetch(
      '/api/v1/applications/' + props.report.application_id + '/verification/' + entry.id + '/file',
      { signal: abort.signal, cache: 'no-store' },
    );
    if (!response.ok) throw Error('无法读取附件，请检查登录状态和访问权限');
    const bytes = await response.arrayBuffer();
    if (abort.signal.aborted) return;
    if (entry.file_type === 'pdf')
      proof.value = { name, pdf: new File([bytes], 'proof.pdf', { type: 'application/pdf' }) };
    else
      proof.value = {
        name,
        url: URL.createObjectURL(new Blob([bytes], { type: 'image/' + entry.file_type })),
      };
  } catch (e) {
    if (!abort.signal.aborted) {
      closeProof();
      notify(problem(e), true);
    }
  }
}
function caption(group: Group) {
  switch (group.last?.action) {
    case 'REQUEST':
      return props.employer ? '等待补充' : '待我补充';
    case 'REPLY':
      return props.employer ? '已补充 · 待复核' : '已提交 · 待核实';
    case 'PASS':
      return '已确认符合';
    case 'FAIL':
      return '已确认不符合';
    default:
      return props.employer ? '待核实' : '待企业核实';
  }
}
</script>
<template>
  <section class="review-box" v-if="groups.length && report.current">
    <div class="row">
      <h3 class="with-icon"><ClipboardCheck />条件核实</h3>
      <span class="counter">已核实 {{ done }} / {{ groups.length }}</span>
    </div>
    <p class="muted mt-2">{{ message }}</p>
    <article v-for="group in groups" :key="group.it.id" :data-review="group.it.id">
      <div class="row flex-wrap">
        <b>{{ group.it.requirement }}</b>
        <span
          class="status"
          :class="{
            ok: group.last?.action === 'PASS',
            negative: group.last?.action === 'FAIL',
            pending: !group.closed,
          }"
          >{{ !report.canVerify && !group.closed ? '已结束' : caption(group) }}</span
        >
      </div>
      <template v-if="group.last">
        <div class="message">
          <div class="stamp">
            <b>{{ titles[group.last.action] }}</b><small>{{ time(group.last.created_at) }}</small>
          </div>
          <p class="pre">{{ group.last.note }}</p>
          <button v-if="group.last.file_type" class="with-icon link" @click="showProof(group.last)">
            <Paperclip />查看证明材料
          </button>
        </div>
        <details class="history">
          <summary><History />核实记录 · {{ group.log.length }}</summary>
          <HistoryPages label="核实记录" :rows="group.log" v-slot="{ item: entry }"
            ><div class="event" :key="entry.id">
              <div class="stamp">
                <b>{{ titles[entry.action] }}</b><small>{{ time(entry.created_at) }}</small>
              </div>
              <small
                >记录 #{{ entry.id }}　{{ entry.action === 'REPLY' ? '求职者' : '招聘人员'
                }}{{ entry.actor ? ' #' + entry.actor : '' }}</small
              >
              <p class="pre">{{ entry.note }}</p>
              <button class="link with-icon" v-if="entry.file_type" @click="showProof(entry)">
                <FileText />查看附件 #{{ entry.id }}
              </button>
            </div></HistoryPages
          >
        </details>
      </template>
      <div v-if="report.canVerify && employer" class="actions">
        <button v-if="group.closed" class="link with-icon" @click="start(group, 'REOPEN')">
          <RotateCcw />重新核实
        </button>
        <template v-else>
          <Button variant="secondary" @click="start(group, 'PASS')"><Check />确认符合</Button>
          <Button variant="outline" class="negative" @click="start(group, 'FAIL')">确认不符合</Button>
          <button
            v-if="group.last?.action !== 'REQUEST'"
            class="link with-icon"
            @click="start(group, 'REQUEST')"
          >
            <MessageSquarePlus />{{ group.last?.action === 'REPLY' ? '再次请求补充' : '请求补充' }}
          </button>
        </template>
      </div>
      <Button
        v-if="report.canVerify && !employer && group.last?.action === 'REQUEST'"
        @click="start(group, 'REPLY')"
        ><Send />补充材料</Button
      >
    </article>
    <Modal
      v-if="form"
      :title="titles[form.action]"
      :subtitle="form.group.it.requirement"
      @close="cancel"
    >
      <form class="stack" @submit.prevent="submit">
        <div class="box" v-if="form.group.last">
          <small>{{ titles[form.group.last.action] }}</small>
          <p class="pre max-h-32 overflow-auto">{{ form.group.last.note }}</p>
        </div>
        <p class="muted">{{ hints[form.action] }}</p>
        <label
          >{{
            form.action === 'REPLY'
              ? '补充说明'
              : form.action === 'REQUEST'
                ? '需要补充的内容'
                : '核实依据'
          }}
          <textarea
            v-model="form.note"
            maxlength="1000"
            required
            rows="4"
            placeholder="填写具体内容，双方可见，请勿填写联系方式或身份证号"
          />
        </label>
        <template v-if="form.action === 'REPLY'">
          <label class="upload"
            ><Paperclip />{{ form.file ? '更换证明材料' : '附加证明材料（可选）'
            }}<small>PDF（最多 10 页）、PNG 或 JPEG，最大 4 MB</small>
            <input type="file" class="sr-only!" accept=".pdf,.jpg,.jpeg,.png" @change="choose" />
          </label>
          <template v-if="form.file">
            <div class="row">
              <span>{{ form.file.name }}</span><button
                type="button"
                aria-label="移除附件"
                @click="form.file = undefined"
              >
                <X />
              </button>
            </div>
            <label class="flex! items-start"
              ><input
                type="checkbox"
                class="mt-1"
                v-model="form.share"
                required
              />附件按原样展示。我已遮盖无关个人信息，同意向该岗位招聘人员分享此附件。</label
            >
          </template>
        </template>
        <p v-if="error" class="danger with-icon" role="alert"><CircleAlert />{{ error }}</p>
        <div class="actions justify-end">
          <Button type="button" variant="secondary" :disabled="busy" @click="cancel">取消</Button>
          <Button
            :variant="form.action === 'FAIL' ? 'destructive' : 'default'"
            :disabled="busy || !form.note.trim() || (!!form.file && !form.share)"
            >{{
              busy ? '提交中…' : form.action === 'REQUEST' ? '发送请求' : titles[form.action]
            }}</Button
          >
        </div>
      </form>
    </Modal>
    <Modal v-if="proof" :title="proof.name" wide @close="closeProof">
      <PdfView v-if="proof.pdf" :source="proof.pdf" />
      <img
        v-else-if="proof.url"
        :src="proof.url"
        alt="补充证明材料"
        class="max-h-[70dvh] object-contain mx-auto"
      />
      <p v-else role="status">正在加载附件…</p>
    </Modal>
  </section>
</template>
<style scoped>
.review-box {
  border-radius: 18px;
  border: 1px solid #d5e4fa;
  background: linear-gradient(145deg, #edf5ff, #f6f9ff);
  padding: 17px;
}
.review-box h3 svg {
  color: #0066cc;
  width: 20px;
  height: 20px;
}
.counter {
  color: #1261bf;
  font-size: 13px;
  font-weight: 600;
}
article {
  background: white;
  border: 1px solid #e1e9f4;
  border-radius: 14px;
  padding: 15px;
  margin-top: 12px;
  display: grid;
  gap: 12px;
}
.pending {
  background: #fff3dd !important;
  color: #915411 !important;
}
.negative {
  color: #b4222f !important;
}
.actions {
  gap: 9px;
}
.actions [data-slot='button'] {
  min-height: 38px;
  padding: 7px 12px;
}
.message {
  background: #f6f8fc;
  padding: 12px;
  border-radius: 10px;
}
.stamp {
  display: flex;
  justify-content: space-between;
  gap: 5px;
  flex-wrap: wrap;
  align-items: center;
  font-size: 13px;
  color: #3b5172;
}
.message p,
.event p {
  font-size: 14px;
  margin: 4px 0;
}
.message small,
.event small {
  font-size: 12px;
  color: #5a6c85;
}
details.history {
  background: transparent;
  padding: 0;
}
.history summary {
  font-size: 13px;
  color: #5a6c85;
  display: flex;
  align-items: center;
  gap: 6px;
}
.history summary:after {
  content: '展开';
  margin-left: auto;
  color: #0066cc;
}
.history[open] summary:after {
  content: '收起';
}
.history svg {
  width: 15px;
  height: 15px;
}
.event {
  padding: 10px 0 2px;
  border-top: 1px solid #e7edf5;
  margin-top: 10px;
}
@media (max-width: 600px) {
  .review-box {
    padding: 12px;
  }
  article {
    padding: 12px;
  }
  .actions [data-slot='button'] {
    font-size: 13px;
    padding: 7px 10px;
  }
}
</style>
