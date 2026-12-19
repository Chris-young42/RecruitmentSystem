export interface ScheduledInterview {
  id: number;
  status: string;
  scheduled: string;
  mode: string;
  company: string;
  title: string;
}

function calendarText(value: string) {
  return value
    .replace(/[\u0000-\u0009\u000b\u000c\u000e-\u001f\u007f]/g, ' ')
    .replace(/([\\;,])/g, '\\$1')
    .replace(/\r\n|\r|\n/g, '\\n');
}

// Fold at 75 UTF-8 bytes, without splitting Chinese characters or surrogate pairs.
function foldLine(line: string) {
  const encoder = new TextEncoder();
  const lines: string[] = [];
  let length = 0;
  let current = '';
  for (const point of line) {
    const size = encoder.encode(point).length;
    if (length + size > 75) {
      lines.push(current);
      current = ' ';
      length = 1;
    }
    length += size;
    current += point;
  }
  lines.push(current);
  return lines.join('\r\n');
}

const stamp = (date: Date) =>
  date
    .toISOString()
    .replaceAll(/[-:]/g, '')
    .replace(/\.\d{3}Z$/, 'Z');

export function calendarEvent(interview: ScheduledInterview, employer: boolean, now = new Date()) {
  if (
    interview.status !== 'SCHEDULED' ||
    !Number.isSafeInteger(interview.id) ||
    !/^\d{4}-\d\d-\d\dT\d\d:\d\d(?::\d\d(?:\.\d{1,9})?)?$/.test(interview.scheduled)
  )
    throw new Error('暂时无法导出，请刷新面试安排');
  // The backend accepts Beijing time. Use an absolute instant for calendar clients abroad.
  const instant = new Date(interview.scheduled + '+08:00');
  if (Number.isNaN(instant.valueOf())) throw new Error('面试时间无效，请联系招聘人员核对');
  const label = employer ? '候选人 #' + interview.id : interview.company;
  return [
    'BEGIN:VCALENDAR',
    'PRODID:-//Resumei//Interview//ZH',
    'VERSION:2.0',
    'CALSCALE:GREGORIAN',
    'BEGIN:VEVENT',
    'UID:interview-' + interview.id + '@resumei.local',
    'DTSTAMP:' + stamp(now),
    'DTSTART:' + stamp(instant),
    'SUMMARY:' + calendarText('面试 · ' + interview.title + ' · ' + label),
    'LOCATION:' + calendarText(interview.mode),
    'CLASS:PRIVATE',
    'END:VEVENT',
    'END:VCALENDAR',
    '',
  ]
    .map(foldLine)
    .join('\r\n');
}

export function downloadInterview(interview: ScheduledInterview, employer: boolean) {
  const data = calendarEvent(interview, employer);
  const url = URL.createObjectURL(new Blob([data], { type: 'text/calendar;charset=utf-8' }));
  const link = document.createElement('a');
  link.href = url;
  link.download = 'interview-' + interview.id + '.ics';
  try {
    document.body.appendChild(link);
    link.click();
  } finally {
    link.remove();
    window.setTimeout(() => URL.revokeObjectURL(url), 1000);
  }
}
