<script setup lang="ts">
import GettingStarted from './GettingStarted.vue';
import { fieldError, useEditGuard, missingFields } from './ux';
import Pager from './Pager.vue';
import ResumeChecklist from './ResumeChecklist.vue';
import { fieldKinds } from './worklist';
import { usePages } from './pages';
import { ref, onMounted, nextTick, computed, defineAsyncComponent } from 'vue';
import {
  LoaderCircle,
  FileText,
  Plus,
  Trash2,
  Sparkles,
  UploadCloud,
  Eye,
  Download,
  CheckCircle2,
  ArrowLeft,
  ArrowRight,
  FileCheck2,
  X,
} from 'lucide-vue-next';
import { useRoute, useRouter } from 'vue-router';
import { Button } from '@/components/ui/button';
import Modal from './Modal.vue';
import { api, post, poll, notify, time, type Row } from './api';
const route = useRoute(),
  router = useRouter();
const target = ref<Row>();
const suggestions = ref<Row[]>([]);
const available = computed(() =>
  suggestions.value.filter(
    (s) =>
      !editing.value?.fields.some(
        (f: Row) =>
          f.text === s.text && f.block === s.block && ['工作', '项目', '技能'].includes(f.kind),
      ),
  ),
);
function reviewQuote(s: Row) {
  excerpt.value = { kind: '技能', block: s.block, text: s.text };
}
const sharing = ref(false);
const excerpt = ref<{ kind: string; block: number; text: string }>();
const tips: Record<string, string> = {
  技能: '具体技能或技术栈',
  项目: '项目名称、你的职责及成果',
  工作: '起止年月和工作职责，例如 2022.01–2024.06',
  岗位: '目标岗位名称或岗位类别',
  薪资: '期望月薪，例如 15–20K 或 15000-20000',
};
const PdfView = defineAsyncComponent(() => import('./PdfView.vue'));
const preview = ref<{ source: number | File; title: string }>();
const page = ref(1),
  sourceMode = ref('pdf'),
  filter = ref('全部');
const kinds = ['学历', '工作', '项目', '技能', '证书', '岗位', '城市', '薪资'];
const editing = ref<Row>(),
  uploading = ref(false),
  text = ref(''),
  title = ref(''),
  file = ref<File>(),
  busy = ref(false),
  selected = ref<Row>(),
  mobile = ref('fields');
const isPdf = computed(() => editing.value?.fileType === 'pdf');
const tabs = ['全部', '待校对', '已确认'];
const { result, loading, failed, fetchPage } = usePages();
function selectTab(name: string) {
  filter.value = name;
  return load(1);
}
function view(source: File | number, title: string, reset = true) {
  if (reset) page.value = 1;
  preview.value = { source, title };
}
const missing = computed(() =>
  kinds.filter((k) => !editing.value?.fields.some((f: Row) => f.kind === k && f.text.trim())),
);
const baseline = ref('');
const dirty = computed(
  () => !!editing.value && JSON.stringify(editing.value.fields) !== baseline.value,
);
const mayLeave = useEditGuard(dirty);
const goBack = computed(() => {
  const url = route.query.back;
  return typeof url === 'string' && /^\/jobs\/\d+(\?[^#]*)?$/.test(url) ? url : '';
});
const drag = ref(false),
  extracting = ref(false);
const errors = computed(
  () =>
    (editing.value?.fields.map((f: Row) => fieldError(f, editing.value!.original)) as string[]) ||
    [],
);
const remaining = computed(() => missingFields(kinds.filter((k) => !missing.value.includes(k))));
const firstInvalid = computed(() => errors.value.findIndex(Boolean));
function jumpField(index: number) {
  const input = document.querySelectorAll<HTMLTextAreaElement>('.field-list textarea')[index];
  input?.focus({ preventScroll: true });
  input?.scrollIntoView({ block: 'center' });
}
function selectField(kind: string) {
  const index = editing.value?.fields.findIndex((f: Row) => f.kind === kind);
  if (index >= 0) jumpField(index);
  else add(0, '', kind);
}
async function load(number = result.page, size = result.size) {
  await fetchPage('/resumes', { state: filter.value === '全部' ? '' : filter.value }, number, size);
}
onMounted(async () => {
  await load();
  if (route.query.edit && !route.query.report && /^\d+$/.test(String(route.query.edit))) {
    await edit(Number(route.query.edit));
  }
  if (route.query.report) {
    const r = await api('/matches/' + Number(route.query.report));
    if (!r.canSupplement) {
      notify('报告已更新或当前投递不可补全，请查看最新报告', true);
      await router.replace('/applications');
      return;
    }
    target.value = r;
    await edit(r.resume_version);
    suggestions.value = await api('/matches/' + r.id + '/skill-suggestions');
  }
});
function back() {
  if (target.value)
    router.replace({ path: '/applications', query: { show: target.value.application_id } });
  else if (goBack.value) router.replace(goBack.value);
  else if (mayLeave()) editing.value = undefined;
}
async function inspectField(id: number, kind: string) {
  await edit(id);
  await nextTick();
  if (editing.value?.id === id) selectField(kind);
}
async function edit(id: number) {
  const data = await api('/resume-versions/' + id);
  baseline.value = JSON.stringify(data.fields);
  editing.value = data;
  window.scrollTo({ top: 0 });
  selected.value = undefined;
  page.value = 1;
  sourceMode.value = isPdf.value ? 'pdf' : 'text';
  mobile.value = 'fields';
}
async function upload() {
  const form = new FormData();
  form.append('title', title.value);
  form.append('text', file.value ? '' : text.value);
  if (file.value) form.append('file', file.value);
  busy.value = true;
  try {
    const result = await post('/resumes', form);
    uploading.value = false;
    title.value = text.value = '';
    file.value = undefined;
    await selectTab('全部');
    await edit(result.id);
  } finally {
    busy.value = false;
  }
}
async function extract() {
  if (!editing.value || busy.value) return;
  const v = editing.value;
  extracting.value = true;
  busy.value = true;
  try {
    const fields = await poll(await post('/resume-versions/' + v.id + '/extract'));
    const before = v.fields.length;
    for (const f of fields)
      if (
        v.fields.length < 80 &&
        !v.fields.some((old: Row) => old.kind === f.kind && old.text === f.text)
      )
        v.fields.push(f);
    notify(
      v.fields.length > before
        ? '已新增 ' + (v.fields.length - before) + ' 条原文引用，请校对内容与分类'
        : fields.length
          ? '没有可新增的字段，请核对已导入内容和条数'
          : '未找到可唯一定位的字段，请从提取文本中引用或手动补充',
      !fields.length,
    );
  } finally {
    busy.value = extracting.value = false;
  }
}
async function confirm() {
  if (!editing.value || busy.value) return;
  if (firstInvalid.value >= 0) {
    sharing.value = false;
    await nextTick();
    jumpField(firstInvalid.value);
    return;
  }
  busy.value = true;
  try {
    if (target.value) {
      const id = target.value.application_id;
      await post('/applications/' + id + '/supplement', {
        reportId: target.value.id,
        fields: editing.value.fields,
      });
      baseline.value = JSON.stringify(editing.value.fields);
      sharing.value = false;
      notify('已提交新版本，正在重新匹配');
      await router.replace({ path: '/applications', query: { show: id } });
      return;
    }
    await post('/resume-versions/' + editing.value.id + '/confirm', editing.value.fields);
    baseline.value = JSON.stringify(editing.value.fields);
    if (goBack.value) {
      notify('简历已保存，已返回岗位');
      await router.replace(goBack.value);
      return;
    }
    editing.value = undefined;
    await selectTab('全部');
    notify('已保存，可用于投递');
  } finally {
    busy.value = false;
  }
}
async function locate(f: Row) {
  selected.value = f;
  page.value = f.block;
  sourceMode.value = 'text';
  mobile.value = 'source';
  await nextTick();
  document.getElementById('b' + f.block)?.scrollIntoView({ block: 'center', behavior: 'smooth' });
}
function choose(e: Event) {
  const input = e.target as HTMLInputElement;
  const picked = input.files?.[0];
  input.value = '';
  pick(picked);
}
function pick(picked?: File) {
  drag.value = false;
  if (!picked) return;
  if (picked.size > 8 * 1024 * 1024 || !/\.(pdf|docx?)$/i.test(picked.name)) {
    notify('请选择不超过 8 MB 的 PDF 或 Word 文件', true);
    return;
  }
  if (title.value === file.value?.name) title.value = '';
  file.value = picked;
  if (!title.value) title.value = picked.name.slice(0, 120);
}
function add(block = 0, content = '', kind = '技能') {
  if (editing.value?.fields.length >= 80) {
    notify('每个版本最多保存 80 条，请先合并重复片段', true);
    return;
  }
  editing.value?.fields.push({ kind, text: content, block });
  mobile.value = 'fields';
  nextTick(() =>
    document.querySelector<HTMLTextAreaElement>('.field-list .box:last-of-type textarea')?.focus(),
  );
}
function cite(block: number, text: string) {
  const selection = window.getSelection();
  const value =
    selection && document.getElementById('b' + block)?.contains(selection.anchorNode)
      ? selection.toString().trim()
      : '';
  excerpt.value = { kind: '', block, text: value && text.includes(value) ? value : text.trim() };
}
function useQuote() {
  const q = excerpt.value;
  if (!q || !editing.value) return;
  const src = editing.value.original[q.block - 1] as string;
  const text = q.text.trim();
  if (!text || !src.includes(text) || src.indexOf(text) !== src.lastIndexOf(text)) {
    notify('请保留一段连续且能在原文中唯一定位的文字', true);
    return;
  }
  excerpt.value = undefined;
  add(q.block, text, q.kind);
}
</script>
<template>
  <section class="wrap page stack" data-page-top>
    <template v-if="!editing">
      <div class="row">
        <h1>我的简历</h1>
        <Button @click="uploading = true"><Plus />新建简历</Button>
      </div>
      <p class="muted subtitle">每次确认都会保留一个版本。更新简历不会影响已投递的内容。</p>
      <button class="link" v-if="failed" @click="load()">简历加载失败，重新加载</button>
      <GettingStarted topic="resume" v-else-if="!loading && !result.counts['']">
        <Button @click="uploading = true"><UploadCloud />上传简历</Button>
      </GettingStarted>
      <div v-else-if="loading && !result.items.length" role="status">正在加载简历…</div>
      <template v-else>
        <div class="tab-row">
          <button
            v-for="tab in tabs"
            :key="tab"
            :aria-pressed="filter === tab"
            @click="selectTab(tab)"
          >
            {{ tab }} <span>{{ result.counts[tab === '全部' ? '' : tab] || 0 }}</span>
          </button>
        </div>
        <div v-if="!result.items.length" class="empty">
          <FileCheck2 />没有{{ filter }}的简历<button class="link" @click="selectTab('全部')">
            查看全部版本
          </button>
        </div>
        <div
          class="panel row flex-wrap file-row resume-version"
          v-for="r in result.items"
          :key="r.id"
        >
          <div class="actions flex-nowrap!">
            <span class="file-icon" :class="{ pdf: r.fileType === 'pdf' }"
              ><FileText /><b>{{ r.fileType?.toUpperCase() || 'TXT' }}</b></span
            >
            <div>
              <h3>{{ r.title }} · V{{ r.version_no }}</h3>
              <div class="actions mt-2">
                <span class="status" :class="{ ok: r.confirmed }"
                  ><CheckCircle2 v-if="r.confirmed" :size="14" />{{
                    r.confirmed ? '已确认' : '待校对'
                  }}</span
                ><small>{{ time(r.created_at) }}</small>
              </div>
            </div>
          </div>
          <div class="version-details">
            <template v-if="r.confirmed">
              <small
                >{{ r.evidenceCount }} 条依据 · {{ fieldKinds(r.fieldKinds).length }} 类信息
                <span v-if="r.applicationCount"> · 用于 {{ r.applicationCount }} 份初始投递</span>
              </small>
              <div v-if="r.fieldKinds" class="version-fields">
                <span v-for="kind in fieldKinds(r.fieldKinds)" :key="kind">{{ kind }}</span>
              </div>
            </template>
            <template v-else>
              <b>还需核对简历内容</b>
              <small>确认要分享的项目、技能等字段后即可投递。</small>
            </template>
          </div>
          <div class="actions">
            <button
              v-if="r.fileType === 'pdf'"
              class="link with-icon"
              @click="view(r.resumeId, r.title)"
            >
              <Eye />预览 PDF
            </button>
            <a
              v-if="r.hasFile"
              :href="'/api/v1/resumes/' + r.resumeId + '/file'"
              class="link with-icon"
              ><Download />下载原件</a
            >
            <Button :variant="r.confirmed ? 'secondary' : 'default'" @click="edit(r.id)"
              >{{ r.confirmed ? '查看与更新' : '开始校对' }}<ArrowRight
            /></Button>
          </div>
        </div>
        <Pager label="简历版本" :data="result" :busy="loading" @change="load" />
        <ResumeChecklist
          v-if="result.items.length && !loading"
          :versions="result.items"
          :kinds="kinds"
          @locate="inspectField"
        />
      </template>
    </template>
    <template v-else>
      <button class="link with-icon self-start" :disabled="busy" @click="back">
        <ArrowLeft />{{ target ? '返回投递进度' : goBack ? '返回岗位' : '返回我的简历' }}
      </button>
      <div class="row flex-wrap">
        <h1>{{ editing.title }}</h1>
        <div class="actions">
          <button
            v-if="isPdf"
            class="link with-icon"
            @click="view(editing.resume_id, editing.title, false)"
          >
            <Eye />预览 PDF
          </button>
          <Button variant="secondary" @click="extract" :disabled="busy"
            ><LoaderCircle v-if="extracting" class="animate-spin" /><Sparkles v-else />{{
              extracting ? '正在提取…' : 'AI 提取'
            }}</Button
          >
        </div>
      </div>
      <div v-if="target" class="supplement-note">
        <strong>补全匹配资料 · {{ target.jobTitle }}</strong>
        <p>
          从此次匹配的简历 V{{ editing.version_no }} 开始校对。可点「AI
          提取」整理经历，也可逐项手动填写。提交前请核对引用内容和分类。
        </p>
      </div>
      <details class="skill-hints" open v-if="available.length">
        <summary>原文中可能遗漏的技能 · {{ available.length }}</summary>
        <p>仅你可见。请核对上下文，确认是自己的经历后再引用。提交新版本前不会用于评分。</p>
        <article v-for="s in available" :key="s.requirement">
          <div class="row flex-wrap">
            <b>{{ s.requirement }}</b><small>第 {{ s.block }} {{ isPdf ? '页' : '段' }}</small>
          </div>
          <p>{{ s.text }}</p>
          <button type="button" class="link" @click="reviewQuote(s)">核对并引用</button>
        </article>
      </details>
      <div class="seg md:hidden!">
        <button @click="mobile = 'source'" :class="{ active: mobile === 'source' }">简历原文</button
        ><button @click="mobile = 'fields'" :class="{ active: mobile === 'fields' }">
          校对字段
        </button>
      </div>
      <div class="grid md:grid-cols-[1.2fr_1fr] gap-6">
        <div class="panel doc" :class="{ 'max-md:hidden': mobile !== 'source' }">
          <div v-if="isPdf" class="seg mb-3">
            <button :class="{ active: sourceMode === 'pdf' }" @click="sourceMode = 'pdf'">
              PDF 原件
            </button>
            <button :class="{ active: sourceMode === 'text' }" @click="sourceMode = 'text'">
              提取文本
            </button>
          </div>
          <h2 v-else>简历原文</h2>
          <PdfView
            v-if="isPdf && sourceMode === 'pdf'"
            compact
            v-model="page"
            :source="editing.resume_id"
            @expand="view(editing.resume_id, editing.title, false)"
          />
          <div v-else>
            <p class="muted mt-2">
              {{
                isPdf
                  ? '先选中一段文字，再点「引用此段」选择字段类型。'
                  : '按段落或表格单元格分块，可直接引用到字段。'
              }}
            </p>
            <div
              class="line"
              v-for="(s, i) in editing.original as string[]"
              :key="i"
              :id="'b' + (i + 1)"
            >
              <div class="row mb-2">
                <small>第 {{ i + 1 }} {{ isPdf ? '页' : '块' }}</small
                ><button v-if="s" class="link" @mousedown.prevent @click="cite(i + 1, s)">
                  引用此段
                </button>
              </div>
              <p v-if="!s && isPdf" class="muted">此页未提取到文字，可查看 PDF 原件并手动补充。</p>
              <div class="pre">
                <template
                  v-if="selected?.block === i + 1 && selected?.text && s.includes(selected.text)"
                  >{{ s.slice(0, s.indexOf(selected.text)) }}<mark>{{ selected.text }}</mark
                  >{{ s.slice(s.indexOf(selected.text) + selected.text.length) }}</template
                ><template v-else>{{ s }}</template>
              </div>
            </div>
          </div>
        </div>
        <div class="panel stack" :class="{ 'max-md:hidden': mobile !== 'fields' }">
          <div class="row">
            <h2>校对字段</h2>
            <span class="status"
              >已填 {{ kinds.length - missing.length }} / {{ kinds.length }} 类</span
            >
          </div>
          <div class="field-map">
            <div class="field-shortcuts" role="group" aria-label="按分类定位或补充">
              <button
                type="button"
                v-for="k in kinds"
                :key="k"
                :class="{ filled: !missing.includes(k) }"
                :title="(missing.includes(k) ? '补充' : '定位') + k + '字段'"
                @click="selectField(k)"
              >
                <Plus v-if="missing.includes(k)" :size="14" /><CheckCircle2 v-else :size="14" />{{
                  k
                }}
              </button>
            </div>
            <p>
              {{
                remaining.length
                  ? '建议核对' + remaining.join('、') + '。只填写真实信息，缺少依据的项目不扣分。'
                  : '已填写五类匹配信息，请核对原文与日期。'
              }}
            </p>
          </div>
          <p class="muted">
            AI 提取会向 DeepSeek 发送脱敏原文。匹配时只使用已确认的脱敏字段，百炼辅助检索。
          </p>
          <details>
            <summary>如何填写工作经历与薪资？</summary>
            <p class="muted">
              工作经历请填写岗位及起止年月，如 2021.01–2023.12。薪资用月薪区间，如
              15000-20000。引用时请保留原文。
            </p>
          </details>
          <div v-if="editing.fields.length" class="field-list stack">
            <div v-for="(f, i) in editing.fields as Row[]" :key="i" class="box stack">
              <div class="flex gap-2">
                <select v-model="f.kind" :aria-label="'第 ' + (i + 1) + ' 条分类'">
                  <option v-for="k in kinds" :key="k">{{ k }}</option>
                </select>
                <select v-model="f.block" :aria-label="'第 ' + (i + 1) + ' 条来源'">
                  <option :value="0">本人补充</option>
                  <option v-for="n in editing.original.length" :key="n" :value="n">
                    第 {{ n }} {{ isPdf ? '页' : '块' }}
                  </option>
                </select>
                <button aria-label="删除字段" @click="editing.fields.splice(i, 1)">
                  <Trash2 :size="18" />
                </button>
              </div>
              <small v-if="tips[f.kind]">{{ tips[f.kind] }}</small>
              <textarea
                v-model="f.text"
                :aria-label="f.kind + '内容 ' + (i + 1)"
                :aria-invalid="!!errors[i]"
                maxlength="1000"
                placeholder="填写内容"
                :rows="f.text.length > 130 ? 6 : 3"
              />
              <p v-if="errors[i]" class="danger">{{ errors[i] }}</p>
              <p v-if="f.kind === '技能' && f.text.length > 160" class="field-warning">
                技能片段较长。请把项目职责、工作日期和求职意向分别归类，方便核对原文。
              </p>
              <button class="link" v-if="f.block" @click="locate(f)">定位原文</button>
            </div>
          </div>
          <Button variant="outline" @click="add()"><Plus />补充字段</Button>
          <div class="edit-footer">
            <button class="danger" v-if="firstInvalid >= 0" @click="jumpField(firstInvalid)">
              第 {{ firstInvalid + 1 }} 条需要修改 · 点击定位
            </button>
            <small v-else-if="dirty">有未保存的修改 · 共 {{ editing.fields.length }} 条</small>
            <Button
              class="w-full"
              :disabled="busy || !editing.fields.length"
              @click="target ? (sharing = true) : confirm()"
              >{{
                busy
                  ? '处理中…'
                  : target
                    ? '核对并提交新版本'
                    : editing.confirmed
                      ? '另存为新版本'
                      : '确认并保存'
              }}</Button
            >
          </div>
        </div>
      </div></template
    >
    <Modal
      v-if="excerpt"
      title="引用原文"
      subtitle="选择内容所属的字段，保留原文里的连续片段。"
      @close="excerpt = undefined"
    >
      <form class="stack" @submit.prevent="useQuote">
        <label
          >字段类型<select v-model="excerpt.kind" required>
            <option disabled value="">请选择字段类型</option>
            <option v-for="k in kinds" :key="k">{{ k }}</option>
          </select></label
        >
        <label>引用内容<textarea v-model="excerpt.text" rows="8" required /></label>
        <small :class="{ danger: excerpt.text.length > 1000 }"
          >{{ excerpt.text.length }} / 1000 字{{
            excerpt.text.length > 1000 ? '，请删去无关段落' : ''
          }}</small
        >
        <Button :disabled="!excerpt.kind || !excerpt.text.trim() || excerpt.text.length > 1000"
          >添加引用</Button
        >
      </form>
    </Modal>
    <Modal
      v-if="sharing && target"
      title="确认补全这份投递？"
      :subtitle="target.jobTitle"
      @close="!busy && (sharing = false)"
    >
      <p>
        将另存一份已确认简历，并向本岗位招聘人员分享更新后的脱敏字段。系统会重新核对硬性条件并计算匹配度，结果可能变化。其他投递和旧报告不受影响。
      </p>
      <div class="actions justify-end">
        <Button variant="secondary" :disabled="busy" @click="sharing = false">返回校对</Button
        ><Button :disabled="busy" @click="confirm">提交并重新匹配</Button>
      </div>
    </Modal>
    <Modal
      v-if="uploading"
      title="新建简历"
      subtitle="仅上传自己的简历，解析后可逐项校对。"
      @close="!busy && (uploading = false)"
    >
      <form class="stack" @submit.prevent="upload">
        <label
          class="upload"
          :class="{ drag }"
          @dragover.prevent="drag = true"
          @dragleave.prevent="drag = false"
          @drop.prevent="pick($event.dataTransfer?.files[0])"
          ><UploadCloud />{{ file ? '重新选择文件' : '点击或拖入 PDF、DOC 或 DOCX，最大 8 MB'
          }}<input class="sr-only!" type="file" accept=".pdf,.doc,.docx" @change="choose"
        /></label>
        <div v-if="file" class="box actions">
          <FileText /><span class="flex-1">{{ file.name }}</span>
          <button
            v-if="/\.pdf$/i.test(file.name)"
            type="button"
            class="link with-icon"
            @click="view(file, file.name)"
          >
            <Eye />预览 PDF
          </button>
          <button
            type="button"
            @click="
              title = title === file?.name ? '' : title;
              file = undefined;
            "
            aria-label="移除文件"
          >
            <X :size="16" />
          </button>
        </div>
        <label
          >简历名称<input
            required
            maxlength="120"
            v-model="title"
            placeholder="例如：后端开发 · 校招"
        /></label>
        <label v-if="!file"
          >或粘贴简历内容<textarea
            v-model="text"
            required
            rows="6"
            placeholder="按段落粘贴，每行可单独引用"
          />
        </label>
        <Button :disabled="busy">{{ busy ? '提取原文中…' : '继续校对' }}</Button>
      </form></Modal
    >
    <Modal v-if="preview" wide :title="preview.title" @close="preview = undefined">
      <PdfView :source="preview.source" v-model="page" />
    </Modal>
  </section>
</template>

<style scoped>
.skill-hints {
  background: white;
  border: 1px solid #dfe8f4;
  border-radius: 16px;
  padding: 18px 20px;
  max-height: 23rem;
  overflow: auto;
}
.skill-hints summary {
  font-weight: 600;
  cursor: pointer;
}
.skill-hints p {
  font-size: 14px;
  line-height: 1.75;
  color: #435778;
  margin: 7px 0;
  text-wrap: pretty;
  overflow-wrap: anywhere;
}
.skill-hints article {
  border-top: 1px solid #e6ecf5;
  margin-top: 12px;
  padding-top: 12px;
}
.skill-hints button {
  font-size: 14px;
}

.supplement-note {
  background: #e8f2ff;
  color: #194d88;
  border-radius: 16px;
  padding: 16px 20px;
}
.supplement-note p {
  font-size: 14px;
  margin-top: 6px;
}
.field-warning {
  font-size: 13px;
  color: #865113;
  background: #fff7e6;
  border-radius: 10px;
  padding: 10px 12px;
}
.field-list textarea {
  line-height: 1.75;
}
</style>
