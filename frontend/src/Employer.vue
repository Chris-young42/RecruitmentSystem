<script setup lang="ts">
import Pager from './Pager.vue';
import { usePages } from './pages';
import { ref, onMounted } from 'vue';
import { Button } from '@/components/ui/button';
import { Plus, Sparkles, BriefcaseBusiness, Building2 } from 'lucide-vue-next';
import { account, api, post, poll, notify, labels, money, type Row } from './api';
import StageFilter from './StageFilter.vue';
import Weights from './Weights.vue';
import Modal from './Modal.vue';
const store = account(),
  company = ref<Row>(store.user?.company || {}),
  editing = ref<Row>(),
  suggested = ref<Row>(),
  closing = ref<Row>(),
  busy = ref(false);
const filter = ref('');
const status = (j: Row) => (j.status === 'CLOSED' ? 'CLOSED' : j.draft ? j.state : j.status);
const { result, loading, failed, fetchPage } = usePages();
async function selectState(status: string) {
  filter.value = status;
  await load(1);
}
async function request() {
  await post('/companies/review-requests', company.value);
  await store.sync();
  company.value = store.user?.company || {};
}
async function load(page = result.page, size = result.size) {
  if (company.value.status === 'APPROVED')
    await fetchPage('/employer/jobs', { state: filter.value }, page, size);
}
onMounted(() => load());
async function open(j?: Row) {
  suggested.value = undefined;
  editing.value = j
    ? JSON.parse(JSON.stringify(j))
    : {
        weights: await api('/rules'),
        profile: {
          months: 0,
          degree: '',
          skills: '',
          bonus: '',
          projects: '',
          certificate: '',
          cityRequired: false,
        },
      };
}
async function save() {
  const j = editing.value!;
  if (j.draft) await api('/job-versions/' + j.draft, 'put', j);
  else {
    const r = await post('/jobs', j);
    j.id = r.id;
    j.draft = r.versionId;
  }
  if (!j.current_version) result.page = 1;
  await load();
}
async function run(action: string) {
  busy.value = true;
  try {
    await save();
    if (action === 'ai') {
      suggested.value = await poll(await post('/jobs/' + editing.value?.id + '/extract'));
      return;
    }
    if (action === 'submit') await transition(editing.value!, 'PENDING');
    if (filter.value) await selectState('');
    editing.value = undefined;
    notify(action === 'submit' ? '已提交审核' : '草稿已保存');
  } finally {
    busy.value = false;
  }
}
async function transition(j: Row, status: string) {
  await post('/jobs/' + j.id + '/transitions', { status });
  closing.value = undefined;
  await load();
}
function adopt() {
  const s = suggested.value!;
  for (const k of ['skills', 'bonus', 'projects', 'months', 'degree', 'certificate'])
    if (s[k] !== undefined) editing.value!.profile[k] = s[k];
  suggested.value = undefined;
}
</script>
<template>
  <section class="wrap page stack" data-page-top>
    <template v-if="company.status !== 'APPROVED'">
      <form class="panel stack narrow" @submit.prevent="request">
        <span class="icon"><Building2 /></span>
        <h1>企业认证</h1>
        <p v-if="company.status === 'PENDING'">资料已提交，审核通过后请重新登录。</p>
        <template v-else
          ><p class="muted">{{ company.note || '提交企业资料，审核通过后可发布岗位和查看候选人。' }}</p>
          <label>企业全称<input v-model="company.name" required maxlength="120" /></label>
          <label
            >企业介绍与认证信息<textarea
              v-model="company.description"
              required
              maxlength="2000"
              rows="6"
            /></label
          ><Button>提交审核</Button></template
        >
      </form></template
    >
    <template v-else-if="!editing">
      <div class="row">
        <h1>岗位管理</h1>
        <Button @click="open()"><Plus />新建岗位</Button>
      </div>
      <p class="muted subtitle with-icon"><Building2 />{{ company.name }}</p>
      <StageFilter
        v-if="result.counts['']"
        :model-value="filter"
        @update:model-value="selectState"
        :counts="result.counts"
        :states="['DRAFT', 'PENDING', 'OPEN', 'PAUSED', 'CLOSED']"
      />
      <button class="link" v-if="failed" @click="load()">岗位加载失败，重新加载</button>
      <p v-else-if="loading && !result.items.length" role="status">正在加载岗位…</p>
      <div class="empty" v-else-if="!result.counts['']">
        <img src="./assets/find.svg" width="130" alt="" />
        <h3>创建第一份岗位画像</h3>
        <p>填写岗位职责和要求，用 AI 提取技能并核对权重。通过审核后即可接收投递。</p>
        <Button @click="open()"><Plus />创建岗位</Button>
      </div>
      <div class="empty" v-else-if="!result.items.length">
        暂无{{ labels[filter] }}的岗位<button class="link" @click="selectState('')">
          查看全部岗位
        </button>
      </div>
      <div class="panel row flex-wrap file-row" v-for="j in result.items" :key="j.id">
        <div class="actions flex-nowrap!">
          <span class="icon"><BriefcaseBusiness /></span>
          <div>
            <h3>
              {{ j.title }} <span class="link ml-2">{{ money(j) }}</span>
            </h3>
            <div class="actions mt-2">
              <span class="status" :class="{ ok: status(j) === 'OPEN' }">{{
                labels[status(j)]
              }}</span><small
                >{{ j.category }} · {{ j.city }} · V{{ j.version_no }}
                {{ j.draft && j.current_version ? ' · 上一版' + labels[j.status] : '' }}</small
              >
            </div>
          </div>
        </div>
        <p v-if="j.note" class="muted">{{ j.note }}</p>
        <div class="actions" v-if="j.state !== 'PENDING' && j.status !== 'CLOSED'">
          <Button variant="secondary" @click="open(j)">{{
            j.draft ? '编辑草稿' : '创建新版本'
          }}</Button>
          <template v-if="!j.draft"
            ><button class="link" @click="transition(j, j.status === 'OPEN' ? 'PAUSED' : 'OPEN')">
              {{ j.status === 'OPEN' ? '暂停' : '恢复' }}</button
            ><button class="danger" @click="closing = j">下架</button></template
          >
        </div>
      </div>
      <Pager label="岗位管理" :data="result" :busy="loading" @change="load" />
    </template>
    <form v-else class="stack" @submit.prevent="run('submit')">
      <div class="row">
        <h1>编辑岗位</h1>
        <button type="button" class="link" @click="editing = undefined">返回列表</button>
      </div>
      <div class="grid lg:grid-cols-2 gap-6 items-start">
        <div class="panel stack">
          <h2><span class="step-no">01</span>岗位信息</h2>
          <label>岗位名称<input v-model="editing.title" required /></label>
          <div class="grid grid-cols-2 gap-3">
            <label>岗位类别<input v-model="editing.category" required placeholder="后端开发" /></label
            ><label>工作城市<input required v-model="editing.city" /></label>
            <label
              >月薪下限（元）<input
                type="number"
                required
                min="1"
                v-model.number="editing.low" /></label
            ><label
              >月薪上限（元）<input type="number" required min="1" v-model.number="editing.high"
            /></label>
          </div>
          <label
            >岗位职责与任职要求<textarea
              v-model="editing.original"
              rows="10"
              required
              maxlength="12000"
            />
          </label>
          <Button type="button" variant="secondary" @click="run('ai')" :disabled="busy"
            ><Sparkles />保存并生成画像</Button
          >
          <div class="box stack" v-if="suggested">
            <h3>AI 修改建议</h3>
            <p>{{ suggested.suggestions }}</p>
            <p>{{ suggested.skills }} · {{ suggested.bonus }} · {{ suggested.projects }}</p>
            <p>
              {{ suggested.degree }} · {{ suggested.months }} 个月 · {{ suggested.city }}
              {{ suggested.salary }}
            </p>
            <div class="actions">
              <Button type="button" @click="adopt">填入画像再校对</Button
              ><button type="button" @click="suggested = undefined">忽略</button>
            </div>
          </div>
        </div>
        <div class="panel stack">
          <h2><span class="step-no">02</span>岗位画像</h2>
          <label>必备技能<input v-model="editing.profile.skills" placeholder="多项用逗号分隔" /></label
          ><label>加分技能<input v-model="editing.profile.bonus" /></label>
          <label
            >项目职责关键词<input v-model="editing.profile.projects" placeholder="订单开发，支付回调"
          /></label>
          <div class="grid grid-cols-2 gap-3">
            <label
              >学历下限<select v-model="editing.profile.degree">
                <option value="">不限</option>
                <option v-for="d in ['高中', '大专', '本科', '硕士', '博士']" :key="d">{{ d }}</option>
              </select></label
            ><label
              >经验目标（月）<input
                type="number"
                min="0"
                max="720"
                v-model.number="editing.profile.months"
            /></label>
          </div>
          <label
            >必需证书<input v-model="editing.profile.certificate" placeholder="留空表示不限"
          /></label>
          <label class="flex! items-center"
            ><input type="checkbox" v-model="editing.profile.cityRequired" />工作城市为硬条件</label
          >
          <label class="flex! items-center"
            ><input
              type="checkbox"
              v-model="editing.profile.skillsRequired"
            />必备技能逐项核实，仅加分技能计入技能分</label
          >
          <h3>匹配权重</h3>
          <Weights v-model="editing.weights" />
        </div>
      </div>
      <div class="actions justify-end">
        <Button type="button" :disabled="busy" variant="secondary" @click="run('save')">保存草稿</Button
        ><Button :disabled="busy">确认并提交审核</Button>
      </div>
    </form>
    <Modal v-if="closing" title="确认下架岗位？" @close="closing = undefined"
      ><p>{{ closing.title }} 下架后不可重新发布，已有投递仍可处理。</p>
      <Button variant="destructive" @click="transition(closing, 'CLOSED')">确认下架</Button></Modal
    >
  </section>
</template>
