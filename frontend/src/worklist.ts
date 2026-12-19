export interface Queue {
  count: number;
  firstId: number | null;
}

export interface Interview {
  applicationId: number;
  title: string;
  company: string;
  scheduled: string;
  mode: string;
  past: boolean;
}

export interface Worklist {
  active: number;
  total: number;
  screening: Queue;
  scheduling: Queue;
  verification: Queue;
  scheduled: number;
  interviews: Interview[];
}

export function workItems(list: Worklist, employer: boolean) {
  const overview = employer
    ? [
        { key: 'screening', label: '待初筛', ...list.screening },
        { key: 'scheduling', label: '待约面', ...list.scheduling },
      ]
    : [
        { key: 'total', label: '累计投递', count: list.total, firstId: null },
        { key: 'active', label: '进行中', count: list.active, firstId: null },
      ];
  return [
    ...overview,
    { key: 'verification', label: employer ? '待复核' : '待补充', ...list.verification },
    {
      key: 'scheduled',
      label: '已约面',
      count: list.scheduled,
      firstId: list.interviews[0]?.applicationId ?? null,
    },
  ];
}

const buckets = [
  { key: 'APPLIED', label: '待初筛' },
  { key: 'SCREENED', label: '待约面' },
  { key: 'SCHEDULED', label: '已约面' },
  { key: 'PASSED', label: '面试通过' },
  { key: 'HIRED', label: '已录用' },
  { key: 'CLOSED', label: '未通过或撤回' },
];

export function recruitmentStages(counts: Record<string, number>) {
  const items = buckets.map((item) => ({
    ...item,
    count:
      item.key === 'CLOSED'
        ? (counts.REJECTED || 0) + (counts.WITHDRAWN || 0)
        : counts[item.key] || 0,
  }));
  const total = items.reduce((sum, item) => sum + item.count, 0);
  return { total, items };
}

export function fieldKinds(value: string | null | undefined) {
  return (value || '')
    .split(',')
    .map((kind) => kind.trim())
    .filter(Boolean);
}
