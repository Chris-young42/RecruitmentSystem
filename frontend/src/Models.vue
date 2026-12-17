<script setup lang="ts">
import { ref, onMounted, computed } from 'vue';
import { LockKeyhole, Cloud, Workflow, CheckCircle2, LoaderCircle } from 'lucide-vue-next';
import { api, post, notify, problem, type Row } from './api';
import { Input } from '@/components/ui/input';
import { Button } from '@/components/ui/button';
import { useEditGuard } from './ux';
import Modal from './Modal.vue';
const services = ref<Row[]>([
  {
    provider: 'deepseek',
    name: 'DeepSeek Flash',
    model: 'deepseek-flash',
    desc: '岗位画像、简历提取、人岗评分、简历评价、面试问题与漏斗解读',
  },
  {
    provider: 'bailian',
    name: '阿里云百炼',
    model: 'text-embedding-v4',
    desc: '生成 1024 维文本向量，为 DeepSeek 提供相关简历片段，辅助语义检索',
  },
]);
const clearing = ref<Row>(),
  ready = ref(false);
const loadError = ref('');
function changed(s: Row) {
  return !!s.key || s.region !== s.savedRegion || s.workspace !== s.savedWorkspace;
}
function reset(s: Row) {
  s.key = '';
  s.region = s.savedRegion;
  s.workspace = s.savedWorkspace;
  s.message = '';
}
useEditGuard(computed(() => ready.value && services.value.some(changed)));
async function load() {
  loadError.value = '';
  try {
    const rows = await api<Row[]>('/admin/models');
    for (const s of services.value) {
      const row = rows.find((x) => x.provider === s.provider);
      Object.assign(s, {
        key: '',
        suffix: row?.suffix,
        savedWorkspace: row?.workspace || '',
        savedRegion: row?.region || 'cn-beijing',
        workspace: row?.workspace || '',
        region: row?.region || 'cn-beijing',
        message: '',
      });
    }
    ready.value = true;
  } catch (e) {
    loadError.value = problem(e);
  }
}
onMounted(load);
async function run(s: Row, op: string) {
  if (s.busy) return;
  s.busy = op;
  s.message = '';
  try {
    const path = '/admin/models/' + s.provider;
    if (op === 'test') {
      s.message = (await post(path + '/test')).message;
      s.error = false;
    } else {
      const result = await api<Row[]>(path, op, {
        key: s.key,
        region: s.region,
        workspace: s.workspace,
      });
      s.suffix = result.find((x) => x.provider === s.provider)?.suffix;
      s.key = '';
      s.error = false;
      if (op === 'delete') {
        s.workspace = '';
        clearing.value = undefined;
      }
      s.savedRegion = s.region;
      s.savedWorkspace = s.workspace;
      notify(op === 'put' ? '已加密保存，配置立即生效' : '已清除配置');
    }
  } catch (e) {
    s.message = problem(e);
    s.error = true;
    clearing.value = undefined;
  } finally {
    s.busy = '';
  }
}
</script>
<template>
  <p v-if="loadError" role="alert">
    {{ loadError }} <button class="link" @click="load">重试</button>
  </p>
  <p v-else-if="!ready" role="status">正在读取配置…</p>
  <div v-else class="grid md:grid-cols-2 gap-6 model-grid">
    <form
      v-for="s in services"
      :key="s.provider"
      :class="['panel stack', s.provider]"
      @input="s.message = ''"
      @submit.prevent="run(s, 'put')"
    >
      <div class="row">
        <span class="icon"><Cloud v-if="s.provider === 'deepseek'" /><Workflow v-else /></span
        ><span class="status" :class="{ ok: s.suffix }">{{
          s.suffix ? '已配置 · •••• ' + s.suffix : '未配置'
        }}</span>
      </div>
      <div>
        <h2>{{ s.name }}</h2>
        <p class="muted mt-2">{{ s.model }}</p>
      </div>
      <p class="muted mb-2">{{ s.desc }}</p>
      <label
        >API Key<Input
          :disabled="!!s.busy"
          v-model.trim="s.key"
          type="password"
          required
          autocomplete="new-password"
          :placeholder="s.suffix ? '输入新密钥以替换原密钥' : '粘贴 API Key'"
      /></label>
      <template v-if="s.provider === 'bailian'">
        <label
          >业务空间 ID<Input
            :disabled="!!s.busy"
            required
            v-model.trim="s.workspace"
            placeholder="百炼控制台中的 Workspace ID"
        /></label>
        <label
          >服务地域<select v-model="s.region" :disabled="!!s.busy">
            <option value="cn-beijing">华北 2（北京）</option>
            <option value="ap-southeast-1">新加坡</option>
          </select></label
        ></template
      >
      <div v-if="s.provider === 'deepseek'" class="box">
        <h3>功能入口</h3>
        <dl class="model-uses">
          <dt>求职者</dt>
          <dd>简历字段提取、AI 分项评分与依据</dd>
          <dt>企业</dt>
          <dd>岗位画像、AI 简历评价、面试问题</dd>
          <dt>管理员</dt>
          <dd>招聘漏斗解读</dd>
        </dl>
      </div>
      <div v-if="changed(s)" class="row muted">
        <span>{{
          s.suffix && !s.key
            ? '变更地域或空间后请重新填写密钥并保存。'
            : '配置尚未保存，保存后可测试连接。'
        }}</span>
        <button type="button" class="link shrink-0" :disabled="!!s.busy" @click="reset(s)">
          撤销修改
        </button>
      </div>
      <div v-if="s.message" :class="s.error ? 'danger' : 'success'" role="status">
        {{ s.message }}
      </div>
      <div class="flex flex-wrap gap-2 mt-auto pt-3">
        <Button :disabled="!!s.busy || !s.key">{{
          s.busy === 'put' ? '正在保存…' : '保存配置'
        }}</Button>
        <Button
          type="button"
          variant="secondary"
          :disabled="!!s.busy || !s.suffix || changed(s)"
          @click="run(s, 'test')"
          ><LoaderCircle v-if="s.busy === 'test'" class="animate-spin" /><CheckCircle2
            v-else
          />测试连接</Button
        >
        <button
          v-if="s.suffix && !changed(s)"
          :disabled="!!s.busy"
          type="button"
          class="danger ml-auto"
          @click="clearing = s"
        >
          清除
        </button>
      </div>
    </form>
  </div>
  <p class="muted flex items-center gap-2">
    <LockKeyhole
      :size="16"
    />密钥保存后不可查看。测试使用已保存的配置，发送固定短文本，可能产生少量调用费用。
  </p>
  <Modal
    v-if="clearing"
    :title="'清除 ' + clearing.name + ' 的密钥？'"
    @close="clearing = undefined"
    ><p>相关 AI 功能将暂停，已生成的报告会保留。</p>
    <Button variant="destructive" @click="run(clearing, 'delete')">确认清除</Button></Modal
  >
</template>
