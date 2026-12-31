import { useState } from 'react';
import { useIsAdmin } from '../admin/AdminScreen';
import { useWeeklyMetrics, type WeeklyNumbers } from '../admin/api';
import { addDays, monthDay } from '../reservation/seoul';
import { AdminGate } from '../web/AdminGate';
import { Icon } from '../web/Icon';
import { Failed, ListLoading } from '../web/parts';

type Line = { key: keyof WeeklyNumbers; label: string; unit: string };

const GROUPS: { title: string; lines: Line[] }[] = [
  {
    title: '회원과 동아리',
    lines: [
      { key: 'activeMembers', label: '활동 회원', unit: '명' },
      { key: 'newMembers', label: '새로 가입', unit: '명' },
      { key: 'activeClubs', label: '활동한 동아리', unit: '곳' },
      { key: 'reservations', label: '연습실 예약', unit: '건' },
    ],
  },
  {
    title: '행사',
    lines: [
      { key: 'hostedEvents', label: '직접 올린 행사', unit: '개' },
      { key: 'collectedEvents', label: '모은 행사', unit: '개' },
      { key: 'views', label: '행사 조회', unit: '번' },
      { key: 'crossSchoolViews', label: '다른 학교 행사 조회', unit: '번' },
      { key: 'linkOpens', label: '신청 링크 열기', unit: '번' },
      { key: 'applications', label: 'SCENE에서 신청', unit: '건' },
    ],
  },
];

/** 웹 서비스 지표: 한 주의 숫자. 앞 주 차이는 서버가 준 값만 적고, 없는 기간 비교는 만들지 않는다 */
export default function AdminMetrics() {
  const [week, setWeek] = useState<string>();
  const query = useWeeklyMetrics(week, useIsAdmin());
  const data = query.data;
  return (
    <AdminGate title="서비스 지표" current="/admin/metrics">
      {query.isPending ? (
        <ListLoading what="숫자를" />
      ) : !data ? (
        <Failed error={query.error} onRetry={() => void query.refetch()} />
      ) : (
        <>
          <div className="stat-grid">
            <div className="stat-card">
              <small>전체 회원</small>
              <b>{`${data.totalMembers.toLocaleString()}명`}</b>
            </div>
            <div className="stat-card">
              <small>전체 동아리</small>
              <b>{`${data.totalClubs.toLocaleString()}곳`}</b>
            </div>
          </div>
          <div className="week-nav">
            <button className="secondary" type="button" disabled={query.isPlaceholderData || data.week <= data.firstWeek} onClick={() => setWeek(addDays(data.week, -7))}>
              <Icon name="back" size={16} />
              앞 주
            </button>
            <div className="week-label">
              <b>{`${monthDay(data.week)} ~ ${monthDay(addDays(data.week, 6))}`}</b>
              {data.finished ? null : <span>이번 주, 지금까지</span>}
            </div>
            <button className="secondary" type="button" disabled={query.isPlaceholderData || !data.finished} onClick={() => setWeek(addDays(data.week, 7))}>
              다음 주
              <Icon name="next" size={16} />
            </button>
          </div>
          {GROUPS.map((g) => (
            <section key={g.title} className="section" style={{ marginTop: 32 }} aria-label={g.title}>
              <div className="section-head"><h2>{g.title}</h2></div>
              <dl className="kvs">
                {g.lines.map((l) => (
                  <div key={l.key} className="kv">
                    <dt>{l.label}</dt>
                    <dd>{valueOf(l, data.numbers, data.previous)}</dd>
                  </div>
                ))}
              </dl>
            </section>
          ))}
          <div style={{ marginTop: 24, display: 'grid', gap: 6 }}>
            {data.previous ? <p className="hint">괄호는 앞 주와의 차이예요.</p> : null}
            {data.numbers.comparableViews != null ? (
              <p className="hint">{`다른 학교 행사 조회는 학교를 비교할 수 있는 조회 ${data.numbers.comparableViews.toLocaleString()}번 중의 숫자예요.`}</p>
            ) : null}
            <p className="hint">한 주는 월요일부터 일요일까지예요. 관리자와 시험 계정은 빼고 세요. 관리자가 바뀌면 지난 숫자도 조금 바뀔 수 있어요.</p>
          </div>
        </>
      )}
    </AdminGate>
  );
}

function valueOf({ key, unit }: Line, now: WeeklyNumbers, before?: WeeklyNumbers): string {
  const value = now[key];
  if (value == null) return '기록 없음';
  const past = before?.[key];
  const diff = past == null ? undefined : value - past;
  return `${value.toLocaleString()}${unit}${diff === undefined ? '' : ` (${diff > 0 ? '+' : ''}${diff.toLocaleString()})`}`;
}
