import { names, type Row } from './api';

export function highlightIds(details: Row): Set<string> {
  if (Array.isArray(details.highlightIds)) return new Set(details.highlightIds);
  // Older reports stored references inside a generated summary.
  const text = String(details.summary || '');
  return new Set(
    (details.items || [])
      .filter((it: Row) => text.includes(it.requirement + '：' + it.judgment + '（' + it.id + '，'))
      .map((it: Row) => it.id),
  );
}
export function point(value: number) {
  return Number(value.toFixed(2)).toString();
}
export function intent(item: Row) {
  return item.intentKind || (item.requirement.endsWith('元/月') ? '薪资' : '岗位');
}
export function breakdown(report: Row) {
  const details = report.details;
  const types: string[] = report.fieldTypes || [];
  return names.map((name, i) => {
    const rows: Row[] = details.items.filter((r: Row) => r.dimension === i);
    const weight = details.weights[i];
    const raw = details.scores[i];
    const score = typeof raw === 'number' && raw > 0 && weight ? raw : null;
    const concerns = rows.filter((it) => it.value === 0);
    const threshold = details.threshold ?? 0.6;
    const reasons: string[] = [];
    if (weight && rows.length) {
      if (i === 0 && report.hardSkills) reasons.push('必备技能不计分，只算加分技能。');
      if (i === 3) {
        const missing = concerns.filter((it) => it.judgment === '简历中未提及').map(intent);
        const mismatch = concerns.filter((it) => it.judgment !== '简历中未提及').map(intent);
        if (missing.length) reasons.push('缺少' + missing.join('、') + '字段。');
        if (mismatch.length) reasons.push(mismatch.join('、') + '与要求未能匹配。');
      } else if (concerns.length) {
        if (
          concerns.every((it) => it.judgment === '简历中未提及') ||
          (i === 2 &&
            !types.includes('工作') &&
            concerns.some((it) => it.judgment === '未找到明确起止月份'))
        ) {
          reasons.push(
            [
              details.skillRule ? '缺少可比较的技能、项目或工作字段。' : '缺少可比较的技能或项目字段。',
              '缺少项目字段，无法比较岗位职责。',
              '缺少工作字段，无法核对相关经历。',
            ][i],
          );
        } else if (i === 2 && concerns.some((it) => it.judgment === '未找到明确起止月份')) {
          reasons.push('请核对工作经历中的起止年月。');
        } else {
          if (concerns.some((it) => it.judgment === '未发现肯定证据'))
            reasons.push('仅发现否定描述或易混淆的名称，请检查原文。');
          const low = concerns.filter(
            (it) => it.judgment === '未找到足够依据' && typeof it.similarity === 'number',
          );
          if (low.length)
            reasons.push(
              (low.length > 1 ? low.length + ' 项中' : '') +
                '最高相似度 ' +
                point(Math.max(...low.map((it) => it.similarity)) * 100) +
                '%，低于 ' +
                point(threshold * 100) +
                '% 门槛。',
            );
        }
      }
    }
    return {
      name,
      weight,
      score,
      reason: reasons.join(''),
      matched: rows.filter((r) => r.value > 0).length,
      total: rows.length,
    };
  });
}
export function verdict(item: Row) {
  if (['人工确认不符合', '条件冲突'].includes(item.judgment)) return 'negative';
  if (item.judgment === '待计算') return 'neutral';
  if (item.dimension < 0) return item.value ? 'positive' : 'attention';
  if (!item.value) return 'attention';
  return item.value < 1 ? 'partial' : 'positive';
}
export function locationLabel(item: Row, unit = '段') {
  if (!item.block_no) return item.source;
  const pos =
    item.end_pos > item.start_pos ? ' · 第 ' + (item.start_pos + 1) + '–' + item.end_pos + ' 字' : '';
  return '原文第 ' + item.block_no + ' ' + unit + pos;
}
