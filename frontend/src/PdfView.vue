<script setup lang="ts">
import { onMounted, onBeforeUnmount, ref, watch } from 'vue';
import {
  ChevronLeft,
  ChevronRight,
  Minus,
  Plus,
  Maximize,
  Download,
  LoaderCircle,
  FileWarning,
  Scaling,
} from 'lucide-vue-next';
import {
  getDocument,
  GlobalWorkerOptions,
  type PDFDocumentLoadingTask,
  type PDFDocumentProxy,
  type RenderTask,
} from 'pdfjs-dist';
import worker from 'pdfjs-dist/build/pdf.worker.min.mjs?url';
import { resumePdf } from './api';

GlobalWorkerOptions.workerSrc = worker;
const props = defineProps<{ source: number | File; compact?: boolean }>();
defineEmits(['expand']);
const page = defineModel<number>({ default: 1 });
const viewport = ref<HTMLDivElement>(),
  sheet = ref<HTMLDivElement>();
const width = ref(0),
  pages = ref(0),
  zoom = ref(100),
  loading = ref(true),
  error = ref('');
const controller = new AbortController();
let task: PDFDocumentLoadingTask | undefined, pdf: PDFDocumentProxy | undefined;
let observer: ResizeObserver,
  rendering: RenderTask | undefined,
  revision = 0;

async function load() {
  error.value = '';
  loading.value = true;
  try {
    if (task) await task.destroy();
    const data =
      typeof props.source === 'number'
        ? await resumePdf(props.source, controller.signal)
        : await props.source.arrayBuffer();
    if (controller.signal.aborted) return;
    task = getDocument({
      data,
      cMapUrl: '/pdf/cmaps/',
      cMapPacked: true,
      standardFontDataUrl: '/pdf/standard_fonts/',
      wasmUrl: '/pdf/wasm/',
      iccUrl: '/pdf/iccs/',
      isEvalSupported: false,
    });
    pdf = await task.promise;
    pages.value = pdf.numPages;
    page.value = Math.min(page.value, pages.value);
    await draw();
  } catch {
    if (!controller.signal.aborted) {
      error.value = '无法打开 PDF，请检查文件是否损坏或已加密。';
      loading.value = false;
    }
  }
}
async function draw() {
  if (!pdf || width.value <= 24 || !sheet.value || !viewport.value) return;
  const token = ++revision;
  rendering?.cancel();
  error.value = '';
  loading.value = true;
  try {
    const p = await pdf.getPage(page.value);
    if (token !== revision) return;
    const base = p.getViewport({ scale: 1 });
    const scale = Math.min(
      ((width.value - 24) * zoom.value) / 100 / base.width,
      9000 / base.height,
      9000 / base.width,
    );
    const size = p.getViewport({ scale });
    const ratio = Math.min(
      2,
      Math.max(1.5, window.devicePixelRatio),
      Math.sqrt(10000000 / (size.width * size.height)),
      10000 / size.height,
    );
    const canvas = document.createElement('canvas');
    canvas.width = Math.ceil(size.width * ratio);
    canvas.height = Math.ceil(size.height * ratio);
    canvas.style.width = size.width + 'px';
    canvas.style.height = size.height + 'px';
    canvas.setAttribute('aria-label', 'PDF 第 ' + page.value + ' 页');
    canvas.setAttribute('role', 'img');
    rendering = p.render({ canvas, viewport: size, transform: [ratio, 0, 0, ratio, 0, 0] });
    await rendering.promise;
    if (token !== revision) return;
    sheet.value.replaceChildren(canvas);
    viewport.value.scrollTo(0, 0);
  } catch {
    if (token === revision) error.value = '此页显示失败，可重试或切换到其他页。';
  } finally {
    if (token === revision) loading.value = false;
  }
}
function go(n: number) {
  if (Number.isInteger(n) && n >= 1 && n <= pages.value) page.value = n;
}
function jump(e: Event) {
  const input = e.target as HTMLInputElement;
  go(Number(input.value));
  input.value = String(page.value);
}
watch([page, width, zoom], draw);
onMounted(() => {
  observer = new ResizeObserver(() => {
    width.value = viewport.value?.clientWidth || 0;
  });
  observer.observe(viewport.value!);
  load();
});
onBeforeUnmount(() => {
  revision++;
  observer.disconnect();
  controller.abort();
  rendering?.cancel();
  void task?.destroy();
});
</script>
<template>
  <div class="pdf-frame" :class="{ compact }" role="region" aria-label="PDF 预览">
    <div class="pdf-tools">
      <button title="上一页" aria-label="上一页" :disabled="page <= 1" @click="go(page - 1)">
        <ChevronLeft />
      </button>
      <input
        aria-label="跳转页码"
        inputmode="numeric"
        :value="page"
        :disabled="!pages"
        @change="jump"
        @keydown.enter.prevent="jump"
      />
      <span>/ {{ pages || '—' }}</span>
      <button title="下一页" aria-label="下一页" :disabled="page >= pages" @click="go(page + 1)">
        <ChevronRight />
      </button>
      <i />
      <button title="缩小" aria-label="缩小" :disabled="zoom <= 50" @click="zoom -= 25">
        <Minus />
      </button>
      <button class="percent" title="适应宽度" aria-label="适应宽度" @click="zoom = 100">
        {{ zoom }}%<Scaling />
      </button>
      <button title="放大" aria-label="放大" :disabled="zoom >= 250" @click="zoom += 25">
        <Plus />
      </button>
      <button v-if="compact" title="展开预览" aria-label="展开预览" @click="$emit('expand')">
        <Maximize />
      </button>
      <a
        v-if="!compact && typeof source === 'number'"
        title="下载原件"
        aria-label="下载原件"
        :href="'/api/v1/resumes/' + source + '/file'"
        ><Download
      /></a>
    </div>
    <div class="stage">
      <div
        ref="viewport"
        tabindex="0"
        aria-label="使用左右方向键翻页"
        class="viewport"
        @keydown.left.prevent="go(page - 1)"
        @keydown.right.prevent="go(page + 1)"
      >
        <div ref="sheet" class="sheet" :class="{ dim: loading || error }" />
      </div>
      <div class="pdf-message" v-if="loading" role="status">
        <LoaderCircle class="animate-spin" />正在渲染 PDF…
      </div>
      <div class="pdf-message" v-else-if="error" role="alert">
        <FileWarning />{{ error }}<button class="link" @click="pdf ? draw() : load()">重试</button>
      </div>
      <span class="sr-only" aria-live="polite">第 {{ page }} 页，共 {{ pages }} 页</span>
    </div>
  </div>
</template>
<style scoped>
.pdf-frame {
  border-radius: 16px;
  overflow: hidden;
  border: 1px solid #dae1eb;
  container-type: inline-size;
}
.pdf-tools {
  background: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 4px;
  padding: 6px;
  color: #425169;
  font-size: 13px;
  flex-wrap: wrap;
}
.pdf-tools :is(button, a) {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-height: 34px;
  min-width: 34px;
  border-radius: 9px;
  gap: 4px;
}
.pdf-tools :is(button:enabled, a):hover {
  background: #edf4ff;
  color: #0066cc;
}
.pdf-tools svg {
  width: 17px;
}
.pdf-tools .percent {
  width: 75px;
}
.pdf-tools i {
  height: 16px;
  border-left: 1px solid #ddd;
  margin: 0 6px;
}
.pdf-tools input:not([type='checkbox']) {
  width: 38px;
  min-height: 30px;
  text-align: center;
  padding: 2px;
  font-size: 14px;
  border-radius: 7px;
}
.stage {
  position: relative;
  background: #edf1f7;
}
.viewport {
  height: min(68dvh, 950px);
  overflow: auto;
  overscroll-behavior: contain;
  padding: 12px;
  scrollbar-gutter: stable;
}
.compact .viewport {
  height: clamp(260px, calc(100dvh - 340px), 760px);
}
.sheet {
  margin: auto;
  width: max-content;
  box-shadow: 0 3px 12px #24385924;
}
.sheet :deep(canvas) {
  display: block;
  max-width: none;
}
.dim {
  opacity: 0.15;
}
.pdf-message {
  position: absolute;
  inset: 0;
  display: grid;
  place-content: center;
  justify-items: center;
  gap: 10px;
  font-size: 14px;
  color: #465977;
  text-align: center;
  padding: 14px;
}
@container (max-width:385px) {
  .pdf-tools {
    gap: 0;
    padding: 4px 0;
  }
  .pdf-tools i,
  .percent svg {
    display: none;
  }
  .pdf-tools .percent {
    width: 46px;
  }
  .pdf-tools :is(button, a) {
    min-width: 30px;
    min-height: 40px;
  }
  .pdf-tools input:not([type='checkbox']) {
    width: 29px;
  }
}
</style>
