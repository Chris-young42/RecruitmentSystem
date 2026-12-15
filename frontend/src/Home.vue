<script setup lang="ts">
import Pager from './Pager.vue';
import { usePages } from './pages';
import { ref, watch, onMounted, computed } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import {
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
import { account, api, post, poll, money, notify, type Row } from './api';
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
function reset() {
  q.value = city.value = '';
  salary.value = 0;
  search();
}
const cities = ref<string[]>([]);
const submitted = ref('');
function search() {
  submitted.value = q.value.trim();
  return turn(1);
}
async function turn(page: number, size = result.size) {
  try {
    if (
      !(await fetchPage(
        '/jobs',
        { q: submitted.value, city: city.value, salary: salary.value, sort: sort.value },
        page,
        size,
      ))
    )
      return;
    filtered.value = !!(submitted.value || city.value || salary.value);
    if (result.extra.cities) {
      cities.value = result.extra.cities;
      directions.value = result.extra.directions;
    }
  } catch {
    /* The list shows a retry action. */
  }
}
onMounted(search);
watch(
  () => route.params.id,
  async (id) => {
    job.value = undefined;
    report.value = version.value = 0;
    confirm.value = false;
    if (id) {
      job.value = await api('/jobs/' + id);
      if (store.user?.role === 'CANDIDATE') {
        resumes.value = await api<Row[]>('/resumes?options=true');
        version.value = resumes.value[0]?.id || 0;
      }
    }
  },
  { immediate: true },
);
async function submit(apply: boolean) {
  if (!job.value || !version.value || busy.value) return;
  busy.value = apply ? 'apply' : 'preview';
  try {
    const res = await post(apply ? '/applications' : '/matches/preview', {
      jobId: job.value.id,
      jobVersion: job.value.versionId,
      resumeVersion: version.value,
    });
    if (apply) {
      notify('投递成功');
      await router.push('/applications');
      return;
    }
    report.value = (await poll(res)).reportId;
  } finally {
    busy.value = '';
    confirm.value = false;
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
          placeholder="搜索职位、公司或方向"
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
          :aria-pressed="q === word"
        >
          {{ word }}
        </button>
      </div>
    </div>
  </section>
  <div class="wrap listing" data-page-top>
    <section>
      <div class="row heading">
        <h2>
          {{ filtered ? '搜索结果' : '在招岗位' }}
          <small v-if="!loading && !failed">{{ result.total }}</small>
        </h2>
        <div class="flex gap-4 items-center">
          <button
            class="with-icon filter-btn"
            :aria-expanded="filter"
            :class="{ link: filter || salary }"
            @click="filter = !filter"
          >
            <SlidersHorizontal :size="16" />筛选{{ salary ? ' · ' + salary / 1000 + 'K+' : '' }}
          </button>
          <select class="small-select" v-model="sort" aria-label="排序" @change="turn(1)">
            <option value="new">最新发布</option>
            <option value="pay">薪资优先</option>
          </select>
        </div>
      </div>
      <div v-if="filter" class="actions pb-5">
        <small>月薪上限</small
        ><button
          v-for="v in [0, 8000, 15000, 25000, 40000]"
          :key="v"
          :class="['chip', { selected: salary === v }]"
          @click="
            salary = v;
            search();
          "
        >
          {{ v ? v / 1000 + 'K 以上' : '薪资不限' }}
        </button>
      </div>
      <div v-if="loading" class="stack"><Skeleton class="h-28 w-full" v-for="i in 3" :key="i" /></div>
      <div v-else-if="failed || !result.items.length" class="empty">
        <img src="./assets/find.svg" alt="" width="128" />
        <div>
          <h3>
            {{ failed ? '暂时无法加载岗位' : filtered ? '没有找到符合条件的岗位' : '暂无在招岗位' }}
          </h3>
          <p>
            {{
              failed
                ? '请检查网络连接，然后重试。'
                : filtered
                  ? '可以换个关键词，或放宽城市和薪资条件。'
                  : candidate
                    ? '新岗位发布后会出现在这里。你可以先准备好简历。'
                    : '通过审核并发布的岗位会显示在这里。'
            }}
          </p>
        </div>
        <button class="link with-icon" @click="failed || !filtered ? search() : reset()">
          <RefreshCw />{{ failed ? '重新加载' : filtered ? '清空筛选，查看全部' : '刷新岗位' }}
        </button>
      </div>
      <div v-else class="jobs">
        <RouterLink v-for="j in result.items" :key="j.id" class="job" :to="'/jobs/' + j.id">
          <span :class="'emblem hue' + (j.id % 6)"><component :is="icons[j.id % 6]" :size="26" /></span>
          <div class="min-w-0 flex-1">
            <div class="row">
              <h3>{{ j.title }}</h3>
              <strong>{{ money(j) }}</strong>
            </div>
            <p class="muted mt-1">{{ j.company }}</p>
            <div class="meta">
              <span>{{ j.city }}</span><span>{{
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
          <ChevronRight class="chev" :size="19" />
        </RouterLink>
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
      系统先核实硬性条件，再由 DeepSeek 逐项评估并说明依据，系统按岗位权重合计。最终决定由招聘人员作出。
    </p>
  </Modal>
  <Modal
    v-if="job"
    :title="job.title"
    :subtitle="job.company + ' · ' + job.city + ' · ' + money(job) + ' / 月'"
    wide
    @close="router.push('/')"
  >
    <h3>工作内容与任职要求</h3>
    <p class="pre">{{ job.original }}</p>
    <div class="box stack">
      <p>
        必备技能　{{ job.profile.skills || '未设置' }}
        {{ job.profile.skillsRequired ? '（需逐项核实）' : '' }}
      </p>
      <p v-if="job.profile.bonus">加分技能　{{ job.profile.bonus }}</p>
      <p>学历　{{ job.profile.degree || '不限' }}　·　经验　{{ job.profile.months || 0 }} 个月</p>
      <p v-if="job.profile.certificate">必需证书　{{ job.profile.certificate }}</p>
      <p v-if="job.profile.cityRequired">工作地点要求　{{ job.city }}</p>
    </div>
    <RouterLink v-if="!store.user" :to="{ path: '/auth', query: { next: route.path } }" class="link"
      >登录后选择简历并投递 →</RouterLink
    >
    <template v-else-if="store.user.role === 'CANDIDATE'">
      <RouterLink v-if="!resumes.length" to="/resumes" class="link">先去确认一份简历 →</RouterLink>
      <template v-else
        ><label
          >选择简历<select
            v-model="version"
            @change="
              report = 0;
              confirm = false;
            "
          >
            <option v-for="r in resumes" :key="r.id" :value="r.id">
              {{ r.title }} · V{{ r.version_no }}
            </option>
          </select></label
        >
        <p class="muted text-sm">
          预览或投递时，DeepSeek
          会结合岗位与已确认的脱敏简历字段评分。企业可对已投递的资料生成简历评价。
        </p>
        <div v-if="!confirm" class="actions">
          <Button variant="secondary" :disabled="!!busy" @click="submit(false)">{{
            busy ? '处理中…' : '预览匹配度'
          }}</Button><Button :disabled="!!busy" @click="confirm = true">投递岗位<ArrowRight /></Button>
        </div>
        <div v-else class="box stack">
          <p>将选定的简历版本提交给{{ job.company }}。同一岗位仅可投递一次。</p>
          <div class="actions">
            <Button variant="secondary" @click="confirm = false">取消</Button
            ><Button :disabled="!!busy" @click="submit(true)">确认投递</Button>
          </div>
        </div>
        <Report v-if="report" :key="report" :id="report" /></template
    ></template>
  </Modal>
</template>
