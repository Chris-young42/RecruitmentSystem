<script setup lang="ts">
import JobProfile from './JobProfile.vue';
import WorkOverview from './WorkOverview.vue';
import Pager from './Pager.vue';
import { usePages } from './pages';
import { ref, watch, computed, onBeforeUnmount, nextTick } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import {
  X,
  Bookmark,
  CheckCircle2,
  LoaderCircle,
  Search,
  MapPin,
  ChevronDown,
  ChevronRight,
  ArrowUpRight,
  SlidersHorizontal,
  RefreshCw,
  Sparkles,
  BookOpen,
  Send,
  ScanLine,
  FileCheck2,
  FileText,
  Code2,
  PenTool,
  Boxes,
  AudioLines,
  ChartNoAxesCombined,
  Layers,
  ArrowRight,
} from 'lucide-vue-next';
import { Button } from '@/components/ui/button';
import { Skeleton } from '@/components/ui/skeleton';
import { missingFields } from './ux';
import { account, labels, problem, api, post, poll, money, notify, type Row } from './api';
import Modal from './Modal.vue';
import Report from './Report.vue';
const store = account(),
  route = useRoute(),
  router = useRouter();
const { result, loading, failed, fetchPage } = usePages();
const resumes = ref<Row[]>([]),
  job = ref<Row>(),
  q = ref(''),
  city = ref(''),
  salary = ref(0),
  sort = ref('new'),
  filter = ref(false);
const version = ref(0),
  report = ref(0),
  confirm = ref(false),
  busy = ref('');
const icons = [Layers, Code2, PenTool, Boxes, ChartNoAxesCombined, AudioLines];
const directions = ref<string[]>([]);
const examples = ['前端开发', '后端开发', '产品经理', 'UI 设计', '数据分析'];
const candidate = computed(() => !store.user || store.user.role === 'CANDIDATE');
const filtered = ref(false);
const signedCandidate = computed(() => store.user?.role === 'CANDIDATE');
const savedOnly = ref(false);
const savingBookmark = ref<number>();
function toggleSavedOnly() {
  savedOnly.value = !savedOnly.value;
  turn(1);
}
async function toggleBookmark(item: Row) {
  if (savingBookmark.value || !signedCandidate.value) return;
  const { id } = item;
  const saved = !item.saved;
  savingBookmark.value = id;
  try {
    await api('/jobs/' + id + '/bookmark', saved ? 'put' : 'delete');
    if (job.value && job.value.id === id) job.value.saved = saved;
    const listed = result.items.find((row) => row.id === id);
    if (listed) listed.saved = saved;
    notify(saved ? '已收藏，可在「我的收藏」中查看' : '已取消收藏');
    result.extra.savedCount = Math.max(0, Number(result.extra.savedCount || 0) + (saved ? 1 : -1));
    if (savedOnly.value || loading.value) {
      const typed = q.value;
      await refresh();
      if (q.value === submitted.value) q.value = typed;
    }
  } catch (e) {
    notify(problem(e), true);
  } finally {
    savingBookmark.value = undefined;
  }
}
const guide = ref(false);
const tips = [
  { icon: FileCheck2, title: '准备简历', note: '上传并核对原文', path: '/resumes' },
  { icon: ScanLine, title: '查看匹配', note: '了解评分与依据', path: '' },
  { icon: Send, title: '跟踪进度', note: '查看投递与面试', path: '/applications' },
];
const dimensions = [
  ['技能语义', '结合实际工作、项目和技术应用，识别不同写法、相近经验和可迁移能力。'],
  ['项目相关性', '比较岗位职责与你在项目中承担的任务，查看哪些要求有原文支持。'],
  ['工作经历', '结合相关经历与岗位要求的年限，核对工作内容和起止年月。'],
  ['求职意向', '比较目标岗位和薪资区间。若工作地点是硬性条件，系统会先核对城市。'],
];
const cities = ref<string[]>([]);
const submitted = ref('');
const selected = computed(() => resumes.value.find((r) => r.id === version.value));
const missing = computed(() => missingFields((selected.value?.fieldKinds || '').split(',')));
const detailError = ref(''),
  actionError = ref(''),
  opening = ref(false);
const reportRoot = ref<HTMLElement>();
const criteria = computed(() =>
  [
    { key: 'q', label: submitted.value },
    { key: 'city', label: city.value },
    { key: 'salary', label: salary.value ? '月薪上限 ≥ ' + salary.value / 1000 + 'K' : '' },
  ].filter((c) => c.label),
);
function reset(key = 'all') {
  if (key === 'all' || key === 'q') q.value = '';
  if (key === 'all' || key === 'city') city.value = '';
  if (key === 'all' || key === 'salary') salary.value = 0;
  search();
}
function search() {
  submitted.value = q.value.trim();
  return turn(1);
}
function turn(page: number, size = result.size) {
  const query = {
    q: submitted.value || undefined,
    city: city.value || undefined,
    salary: salary.value || undefined,
    saved: savedOnly.value ? '1' : undefined,
    sort: sort.value === 'new' ? undefined : sort.value,
    page: page === 1 ? undefined : page,
    size: size === 10 ? undefined : size,
  };
  if (router.resolve({ path: '/', query }).fullPath === route.fullPath) return refresh();
  return router.replace({ path: '/', query });
}
function fromQuery(k: string) {
  const v = route.query[k];
  return typeof v === 'string' ? v : '';
}
async function refresh() {
  q.value = submitted.value = fromQuery('q').slice(0, 120);
  city.value = fromQuery('city').slice(0, 80);
  salary.value = [8000, 15000, 25000, 40000].includes(Number(fromQuery('salary')))
    ? Number(fromQuery('salary'))
    : 0;
  savedOnly.value = signedCandidate.value && fromQuery('saved') === '1';
  sort.value = fromQuery('sort') === 'pay' ? 'pay' : 'new';
  const n = Number(fromQuery('page')),
    limit = Number(fromQuery('size'));
  filtered.value = !!criteria.value.length;
  try {
    if (
      !(await fetchPage(
        '/jobs',
        {
          q: submitted.value,
          city: city.value,
          salary: salary.value,
          sort: sort.value,
          savedOnly: savedOnly.value ? 1 : '',
        },
        Number.isInteger(n) && n > 0 && n < 2147483647 ? n : 1,
        [5, 10, 20, 50].includes(limit) ? limit : 10,
      ))
    )
      return;
    cities.value = result.extra.cities || [];
    if (city.value && !cities.value.includes(city.value)) cities.value.unshift(city.value);
    directions.value = result.extra.directions || [];
    if (fromQuery('page') && result.page !== n) {
      await router.replace({
        path: route.path,
        query: { ...route.query, page: result.page === 1 ? undefined : result.page },
      });
    }
  } catch {
    /* inline retry */
  }
}
watch(() => JSON.stringify(route.query), refresh, { immediate: true });
let request = 0;
onBeforeUnmount(() => {
  request++;
});
async function openJob() {
  const id = String(route.params.id || ''),
    token = ++request;
  job.value = undefined;
  resumes.value = [];
  detailError.value = actionError.value = busy.value = '';
  report.value = version.value = 0;
  opening.value = !!id;
  confirm.value = false;
  if (!id) return;
  try {
    if (!/^\d+$/.test(id)) throw new Error('岗位链接无效');
    const current = await api('/jobs/' + id);
    if (token !== request) return;
    const versions =
      store.user?.role === 'CANDIDATE' && !current.application
        ? await api<Row[]>('/resumes?options=true')
        : [];
    if (token !== request) return;
    resumes.value = versions;
    version.value = versions[0]?.id || 0;
    job.value = current;
  } catch (e) {
    if (token === request) detailError.value = problem(e);
  } finally {
    if (token === request) opening.value = false;
  }
}
watch(() => route.params.id, openJob, { immediate: true });
function closeJob() {
  if (busy.value === 'apply') return;
  const destination = { path: '/', query: route.query };
  if (window.history.state?.back === router.resolve(destination).fullPath) router.back();
  else router.replace(destination);
}
async function submit(apply: boolean) {
  if (!job.value || !version.value || busy.value) return;
  const token = request,
    chosen = version.value;
  busy.value = apply ? 'apply' : 'preview';
  actionError.value = '';
  if (!apply) report.value = 0;
  try {
    const res = await post(apply ? '/applications' : '/matches/preview', {
      jobId: job.value.id,
      jobVersion: job.value.versionId,
      resumeVersion: chosen,
    });
    if (token !== request) return;
    if (apply) {
      notify('投递成功，可在「投递进度」跟踪处理结果');
      await router.push('/applications');
      return;
    }
    const result = await poll(res);
    if (token !== request || chosen !== version.value) return;
    report.value = result.reportId;
    await nextTick();
    reportRoot.value?.scrollIntoView({ block: 'start' });
  } catch (e) {
    if (token === request) actionError.value = problem(e);
  } finally {
    if (token === request) {
      busy.value = '';
      confirm.value = false;
    }
  }
}
</script>
<template>
  <section class="hero">
    <svg class="waves" viewBox="0 0 1600 380" preserveAspectRatio="none" aria-hidden="true">
      <defs>
        <linearGradient id="wave" x1="0" x2="1" y1="0" y2="0">
          <stop stop-color="#418dff" />
          <stop offset=".18" stop-color="#61d6ff" />
          <stop offset=".5" stop-color="#e4f2ff" />
          <stop offset=".82" stop-color="#8f9ffc" />
          <stop offset="1" stop-color="#8c7cff" />
        </linearGradient>
        <linearGradient id="light" x1=".5" x2=".5" y1="0" y2="1">
          <stop stop-color="white" stop-opacity=".85" />
          <stop offset="1" stop-color="white" stop-opacity="0" />
        </linearGradient>
      </defs>
      <path
        d="M-50 30C310 320 365 372 870 380S1260 285 1650 58V400H-50Z"
        fill="url(#wave)"
        opacity=".36"
      />
      <path
        v-for="i in 58"
        :key="i"
        :d="
          'M-50 ' +
          (30 + i * 5.2) +
          ' C380 ' +
          (460 - i * 3.4) +
          ' 470 ' +
          (340 + i * 3) +
          ' 850 ' +
          (390 + i) +
          ' S1420 ' +
          (295 - i * 3.7) +
          ' 1650 ' +
          (55 + i * 5)
        "
        fill="none"
        stroke="white"
        stroke-width="1.25"
        opacity=".56"
      />
      <path d="M-50 260C205 105 400 405 830 390S1430 150 1650 230V400H-50Z" fill="url(#light)" />
      <path
        d="M-40 220C235 152 350 410 760 395S1410 120 1650 240"
        stroke="white"
        stroke-opacity=".85"
        stroke-width="2"
        fill="none"
      />
      <path
        d="M1060 310C1430 290 1460 165 1310 167S1260 266 1368 119"
        stroke="#6995ea"
        stroke-opacity=".58"
        stroke-dasharray="6 7"
        stroke-width="1.6"
        fill="none"
      />
    </svg>
    <img class="plane" src="./assets/plane.svg" alt="" />
    <div class="hero-content">
      <h1>寻找<span>下一份工作</span></h1>
      <p>从你的经历出发，读懂每一次匹配。</p>
      <form class="searchbar" @submit.prevent="search">
        <div class="city">
          <MapPin :size="19" /><span>{{ city || '全国' }}</span
          ><ChevronDown :size="14" /><select aria-label="城市" v-model="city" @change="search">
            <option value="">全国</option>
            <option v-for="s in cities" :key="s">{{ s }}</option>
          </select>
        </div>
        <Search :size="20" class="hidden sm:block text-gray-400 shrink-0" /><input
          type="search"
          v-model="q"
          aria-label="岗位关键词"
          maxlength="120"
          placeholder="搜索职位、技能或公司"
        />
        <Button
          ><span class="hidden sm:inline">搜索岗位</span><Search class="sm:hidden" /><span
            class="sr-only"
            >搜索</span
          ></Button
        >
      </form>
      <div class="shortcuts">
        <span>{{ directions.length ? '在招方向' : '试试搜索' }}</span>
        <button
          v-for="word in directions.length ? directions : examples"
          :key="word"
          @click="
            q = word;
            search();
          "
          :aria-pressed="submitted === word"
        >
          {{ word }}
        </button>
      </div>
    </div>
  </section>
  <div class="wrap listing" :class="{ 'searching-jobs': filtered || savedOnly }" data-page-top>
    <section>
      <div class="row heading" :class="{ 'personal-heading': signedCandidate }">
        <div class="listing-title">
          <h2>
            {{ savedOnly ? '收藏的岗位' : filtered ? '搜索结果' : '在招岗位' }}
            <small v-if="!loading && !failed">{{ result.total }}</small>
          </h2>
          <button
            v-if="signedCandidate"
            class="bookmark-filter with-icon"
            @click="toggleSavedOnly"
            :aria-pressed="savedOnly"
          >
            <Bookmark :size="16" :fill="savedOnly ? 'currentColor' : 'none'" />
            {{ savedOnly ? '返回全部' : '我的收藏'
            }}<span v-if="!savedOnly && result.extra.savedCount">{{
              result.extra.savedCount
            }}</span>
          </button>
        </div>
        <div class="flex gap-4 items-center">
          <button
            class="with-icon filter-btn"
            :aria-expanded="filter"
            :class="{ link: filter || salary }"
            @click="filter = !filter"
          >
            <SlidersHorizontal :size="16" />筛选
          </button>
          <select class="small-select" v-model="sort" aria-label="排序" @change="turn(1)">
            <option value="new">{{ savedOnly ? '最近收藏' : '最新发布' }}</option>
            <option value="pay">薪资优先</option>
          </select>
        </div>
      </div>
      <div v-if="criteria.length" class="applied-filters">
        <button
          v-for="c in criteria"
          :key="c.key"
          :aria-label="'移除筛选 ' + c.label"
          @click="reset(c.key)"
        >
          <span>{{ c.label }}</span><X :size="14" />
        </button>
        <button class="link" v-if="criteria.length > 1" @click="reset()">清空筛选</button>
      </div>
      <div v-if="filter" class="actions pb-5">
        <small>月薪上限</small
        ><button
          v-for="v in [0, 8000, 15000, 25000, 40000]"
          :key="v"
          :aria-pressed="salary === v"
          :class="['chip', { selected: salary === v }]"
          @click="
            salary = v;
            search();
          "
        >
          {{ v ? v / 1000 + 'K 以上' : '薪资不限' }}
        </button>
      </div>
      <div v-if="loading" class="stack">
        <Skeleton class="h-28 w-full" v-for="i in 3" :key="i" />
      </div>
      <div v-else-if="failed || !result.items.length" class="empty">
        <img src="./assets/find.svg" alt="" width="128" />
        <div>
          <h3>
            {{
              failed
                ? '暂时无法加载岗位'
                : filtered
                  ? '没有找到符合条件的岗位'
                  : savedOnly
                    ? '暂无在招的收藏岗位'
                    : '暂无在招岗位'
            }}
          </h3>
          <p>
            {{
              failed
                ? '请检查网络连接，然后重试。'
                : filtered
                  ? '可以换个关键词，或放宽城市和薪资条件。'
                  : savedOnly
                    ? '在岗位旁点收藏，方便下次继续查看。已暂停或下架的岗位会自动隐藏。'
                    : candidate
                      ? '新岗位发布后会出现在这里。你可以先准备好简历。'
                      : '通过审核并发布的岗位会显示在这里。'
            }}
          </p>
        </div>
        <button
          v-if="savedOnly && !failed && !filtered"
          class="link with-icon"
          @click="toggleSavedOnly"
        >
          浏览在招岗位<ArrowRight />
        </button>
        <button v-else class="link with-icon" @click="failed || !filtered ? search() : reset()">
          <RefreshCw />{{ failed ? '重新加载' : filtered ? '清空筛选，查看全部' : '刷新岗位' }}
        </button>
      </div>
      <div v-else class="jobs">
        <article class="job-entry" v-for="j in result.items" :key="j.id">
          <RouterLink class="job" :to="{ path: '/jobs/' + j.id, query: route.query }">
            <span :class="'emblem hue' + (j.id % 6)"
              ><component :is="icons[j.id % 6]" :size="26"
            /></span>
            <div class="min-w-0 flex-1">
              <div class="row">
                <h3 class="list-title" :title="j.title">{{ j.title }}</h3>
                <strong>{{ money(j) }}</strong>
              </div>
              <p class="muted mt-1" :class="{ 'has-bookmark': signedCandidate }">
                <span class="truncate" :title="j.company">{{ j.company }}</span>
                <span v-if="j.applicationId" class="applied-mark"
                  ><CheckCircle2 :size="13" />已投递</span
                >
              </p>
              <div class="meta">
                <span class="truncate" :title="j.city">{{ j.city }}</span><span>{{
                  j.profile.months
                    ? Math.round((j.profile.months / 12) * 10) / 10 + ' 年经验'
                    : '经验不限'
                }}</span
                ><span>{{ j.profile.degree || '学历不限' }}</span>
              </div>
              <div class="skills" v-if="j.profile.skills">
                <span
                  v-for="(skill, k) in String(j.profile.skills)
                    .split(/[,，、；;]/)
                    .filter(Boolean)
                    .slice(0, 4)"
                  :key="k"
                  >{{ skill }}</span
                >
              </div>
            </div>
            <ChevronRight v-if="!signedCandidate" class="chev" :size="19" />
          </RouterLink>
          <button
            v-if="signedCandidate"
            :disabled="!!savingBookmark"
            :aria-pressed="!!j.saved"
            class="bookmark-toggle"
            @click="toggleBookmark(j)"
            :title="j.saved ? '取消收藏' : '收藏岗位'"
            :aria-label="(j.saved ? '取消收藏' : '收藏岗位') + ' · ' + j.title"
          >
            <LoaderCircle v-if="savingBookmark === j.id" class="animate-spin" :size="18" />
            <Bookmark v-else :size="19" :fill="j.saved ? 'currentColor' : 'none'" />
          </button>
        </article>
      </div>
      <Pager v-if="!failed" label="在招岗位" :data="result" :busy="loading" @change="turn" />
      <div v-if="candidate" class="quick-path">
        <component
          v-for="item in tips"
          :key="item.title"
          :is="item.path ? 'RouterLink' : 'button'"
          :to="item.path || undefined"
          @click="!item.path && (guide = true)"
        >
          <span><component :is="item.icon" /></span>
          <div>
            <b>{{ item.title }}</b><small>{{ item.note }}</small>
          </div>
          <ChevronRight :size="16" />
        </component>
      </div>
    </section>
    <aside v-if="candidate" class="stack side-tools">
      <WorkOverview v-if="signedCandidate" />
      <RouterLink class="aside" to="/resumes">
        <img src="./assets/resume.svg" alt="" />
        <span class="with-icon"><Sparkles />AI 简历助手</span>
        <h2>让经历被看见</h2>
        <p>提取技能与项目经历，<br />对照原文逐项确认。</p>
        <span class="link with-icon"
          ><FileText />{{ store.user ? '我的简历' : '上传简历' }}<ArrowUpRight
        /></span>
      </RouterLink>
      <section class="panel help-box">
        <h3 class="with-icon"><BookOpen />求职指南</h3>
        <button @click="guide = true">匹配度是怎么算的？<ChevronRight /></button>
        <details>
          <summary>简历缺少证据是什么意思？</summary>
          <p>
            系统没有找到能支持某项要求的简历原文。可以在校对时引用相关项目或工作片段，保留真实描述。
          </p>
        </details>
        <details>
          <summary>企业能看到我的原件吗？</summary>
          <p>
            简历原件仅本人可见。招聘人员可以查看脱敏画像、匹配依据，以及你在补充材料时主动分享的附件。
          </p>
        </details>
      </section>
    </aside>
  </div>
  <Modal
    v-if="guide"
    title="如何读懂匹配度"
    subtitle="在岗位详情选择已确认的简历，点击「预览匹配度」即可查看报告。"
    @close="guide = false"
  >
    <div>
      <div v-for="(item, i) in dimensions" :key="item[0]" class="line">
        <b
          ><span class="link mr-2">0{{ i + 1 }}</span
          >{{ item[0] }}</b
        >
        <p class="muted mt-1">{{ item[1] }}</p>
      </div>
    </div>
    <p class="box muted">
      系统先核实硬性条件，再由 DeepSeek
      逐项评估。缺少依据的要求不扣分。部分可评时只显示参考分，全部评完才参与分数排名。
    </p>
  </Modal>
  <Modal
    v-if="opening || detailError"
    :title="opening ? '正在打开岗位' : '暂时无法打开岗位'"
    @close="closeJob"
  >
    <p role="status" v-if="opening" class="muted with-icon">
      <LoaderCircle class="animate-spin" />正在读取岗位信息…
    </p>
    <template v-else
      ><p class="muted">{{ detailError }}。岗位可能已暂停或下架。</p>
      <div class="actions">
        <Button @click="openJob">重试</Button
        ><button class="link" @click="closeJob">返回岗位列表</button>
      </div></template
    >
  </Modal>
  <Modal
    v-if="job"
    :title="job.title"
    :subtitle="job.company + ' · ' + job.city + ' · ' + money(job) + ' / 月'"
    wide
    @close="closeJob"
  >
    <div class="row flex-wrap">
      <h3>工作内容与任职要求</h3>
      <button
        v-if="signedCandidate"
        type="button"
        class="bookmark-filter with-icon"
        @click="toggleBookmark(job)"
        :disabled="!!savingBookmark"
        :aria-pressed="!!job.saved"
      >
        <Bookmark :size="16" :fill="job.saved ? 'currentColor' : 'none'" />{{
          job.saved ? '已收藏' : '收藏岗位'
        }}
      </button>
    </div>
    <p class="pre">{{ job.original }}</p>
    <JobProfile
      class="box"
      :profile="{
        ...job.profile,
        degree: job.profile.degree || '不限',
        city: job.profile.cityRequired ? job.city : '',
        salary: '',
      }"
    />
    <RouterLink
      v-if="!store.user"
      :to="{ path: '/auth', query: { next: route.fullPath } }"
      class="link"
      >登录后选择简历并投递 →</RouterLink
    >
    <template v-else-if="store.user.role === 'CANDIDATE'">
      <div v-if="job.application" class="box row flex-wrap">
        <b>投递状态 · {{ labels[job.application.status] }}</b>
        <RouterLink
          class="link with-icon"
          :to="{ path: '/applications', query: { show: job.application.id } }"
          >查看投递进度<ArrowRight
        /></RouterLink>
      </div>
      <RouterLink
        v-else-if="!resumes.length"
        :to="{ path: '/resumes', query: { back: route.fullPath } }"
        class="link"
        >先去确认一份简历 →</RouterLink
      >
      <template v-else
        ><label
          >选择简历<select
            v-model="version"
            :disabled="!!busy"
            @change="
              actionError = '';
              report = 0;
              confirm = false;
            "
          >
            <option v-for="r in resumes" :key="r.id" :value="r.id">
              {{ r.title }} · V{{ r.version_no }}
            </option>
          </select></label
        >
        <div class="share-check" v-if="selected?.fieldKinds">
          <div class="row">
            <strong>本次分享的简历信息</strong
            ><RouterLink
              class="link"
              :to="{ path: '/resumes', query: { edit: version, back: route.fullPath } }"
              >校对简历</RouterLink
            >
          </div>
          <div class="skills">
            <span v-for="k in selected.fieldKinds.split(',')" :key="k">{{ k }}</span>
          </div>
          <p v-if="missing.length">
            尚未单独填写{{ missing.join('、') }}。缺少依据的项目不扣分，可能只能生成参考分。
          </p>
          <p>DeepSeek 仅分析已确认的脱敏字段。投递后，企业可查看这些字段并生成评价。</p>
        </div>
        <p v-if="actionError" class="danger" role="alert">{{ actionError }}</p>
        <div v-if="!confirm" class="actions">
          <Button variant="secondary" :disabled="!!busy" @click="submit(false)">{{
            busy ? '正在分析匹配度…' : '预览匹配度'
          }}</Button><Button :disabled="!!busy" @click="confirm = true"
            >投递岗位<ArrowRight
          /></Button>
        </div>
        <div v-else class="box stack">
          <p>
            将「{{ selected?.title }} · V{{ selected?.version_no }}」提交给{{
              job.company
            }}。同一岗位仅可投递一次。
          </p>
          <div class="actions">
            <Button variant="secondary" :disabled="!!busy" @click="confirm = false">取消</Button
            ><Button :disabled="!!busy" @click="submit(true)">{{
              busy ? '正在投递…' : '确认投递'
            }}</Button>
          </div>
        </div>
        <div v-if="report" ref="reportRoot" class="preview-result">
          <Report :key="report" :id="report" /></div></template
    ></template>
  </Modal>
</template>
