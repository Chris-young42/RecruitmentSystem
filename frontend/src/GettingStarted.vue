<script setup lang="ts">
import { computed } from 'vue';
import {
  BadgeCheck,
  Bookmark,
  BriefcaseBusiness,
  CalendarDays,
  FileCheck2,
  ListChecks,
  ScanText,
  Send,
  SlidersHorizontal,
  UserRoundSearch,
} from 'lucide-vue-next';
import resume from './assets/resume.svg';
import find from './assets/find.svg';
import plane from './assets/plane.svg';

const props = defineProps<{ topic: 'resume' | 'vacancy' | 'applications' | 'candidates' }>();
const guides = {
  resume: {
    image: resume,
    title: '添加你的第一份简历',
    note: '上传 PDF、Word 或粘贴简历内容，保留原文以便校对。',
    steps: [
      { icon: ScanText, title: '提取经历', note: '用 AI 整理项目、技能与工作经历，也可手动补充。' },
      {
        icon: FileCheck2,
        title: '对照原文校对',
        note: '预览 PDF，引用原文，确认后保存为可投递版本。',
      },
      { icon: Send, title: '选择岗位投递', note: '在岗位详情中预览匹配度，再决定是否投递。' },
    ],
  },
  vacancy: {
    image: find,
    title: '创建第一份岗位画像',
    note: '可以先保存草稿，确认职责和筛选条件后再提交审核。',
    steps: [
      {
        icon: BriefcaseBusiness,
        title: '写清岗位要求',
        note: '准备工作城市、月薪范围与实际职责，标明必备技能和加分项。',
      },
      {
        icon: SlidersHorizontal,
        title: '核对画像和权重',
        note: '手动填写或用 AI 提取，再核对技能、项目、经历和意向的比重。',
      },
      {
        icon: BadgeCheck,
        title: '提交发布',
        note: '管理员通过审核后，求职者就能搜索和投递该岗位。',
      },
    ],
  },
  applications: {
    image: plane,
    title: '还没有投递记录',
    note: '投递后，可以在这里核对匹配依据、回复补充请求、查看面试日程。',
    steps: [
      {
        icon: FileCheck2,
        title: '确认简历',
        note: '核对简历中的项目和技能，确认保存要分享的版本。',
      },
      {
        icon: Bookmark,
        title: '筛选和收藏',
        note: '按岗位、城市或薪资筛选。用收藏夹保留感兴趣的职位。',
      },
      {
        icon: Send,
        title: '查看匹配并投递',
        note: '打开岗位详情，选择简历。预览匹配不会自动投递。',
      },
    ],
  },
  candidates: {
    image: find,
    title: '还没有收到投递',
    note: '候选人按岗位版本归类。可以先检查企业认证和岗位发布状态。',
    steps: [
      {
        icon: UserRoundSearch,
        title: '查看候选人',
        note: '收到投递后，可以按招聘进度和匹配状态筛选。',
      },
      {
        icon: ListChecks,
        title: '核对原文依据',
        note: '在匹配报告中查看证据，遇到存疑内容可请求候选人补充。',
      },
      {
        icon: CalendarDays,
        title: '安排面试',
        note: '初筛通过后填写时间和地点，面试结束后记录处理结果。',
      },
    ],
  },
};
const guide = computed(() => guides[props.topic]);
</script>
<template>
  <section class="panel intro-flow" :aria-label="guide.title">
    <div class="resume-intro">
      <img :src="guide.image" alt="" />
      <div>
        <h2>{{ guide.title }}</h2>
        <p>{{ guide.note }}</p>
        <div class="guide-actions"><slot /></div>
      </div>
    </div>
    <div class="steps">
      <div v-for="step in guide.steps" :key="step.title">
        <component :is="step.icon" aria-hidden="true" /><strong>{{ step.title }}</strong>
        <p>{{ step.note }}</p>
      </div>
    </div>
  </section>
</template>
<style scoped>
.guide-actions {
  display: flex;
  align-items: center;
  gap: 20px;
  flex-wrap: wrap;
}
.resume-intro p {
  max-width: 35em;
  line-height: 1.75;
}
.steps p {
  line-height: 1.75;
}
@media (max-width: 760px) {
  .guide-actions {
    justify-content: center;
    gap: 14px;
  }
}
</style>
