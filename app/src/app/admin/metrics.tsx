import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { AdminScreen, useIsAdmin } from '../../admin/AdminScreen';
import { useWeeklyMetrics, type WeeklyNumbers } from '../../admin/api';
import { messageOf } from '../../api/errors';
import { addDays, monthDay } from '../../reservation/seoul';
import { ListLoading } from '../../ui/blocks';
import { ErrorState, InfoRow, MenuCard, Note, Section, StepButton, Text } from '../../ui/kit';
import { color, space, type } from '../../ui/tokens';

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

/** 서비스 지표: 한 주의 숫자 (서비스 관리자, FN-65). 이름은 나오지 않는다 */
export default function Metrics() {
  const [week, setWeek] = useState<string>();
  const query = useWeeklyMetrics(week, useIsAdmin());
  const data = query.data;
  return (
    <AdminScreen title="서비스 지표">
      {query.isPending ? (
        <ListLoading what="숫자를" />
      ) : !data ? (
        <ErrorState message={messageOf(query.error)} onRetry={() => query.refetch()} />
      ) : (
        <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
          <MenuCard>
            <InfoRow label="전체 회원" value={`${data.totalMembers.toLocaleString()}명`} />
            <InfoRow label="전체 동아리" value={`${data.totalClubs.toLocaleString()}곳`} />
          </MenuCard>
          <View style={{ flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' }}>
            <StepButton dir="prev" name="앞 주" disabled={query.isPlaceholderData || data.week <= data.firstWeek} onPress={() => setWeek(addDays(data.week, -7))} />
            <View style={{ alignItems: 'center', gap: 2 }}>
              <Text style={type.bodyStrong}>{`${monthDay(data.week)} ~ ${monthDay(addDays(data.week, 6))}`}</Text>
              {data.finished ? null : <Text style={[type.rowSub, { color: color.sub }]}>이번 주, 지금까지</Text>}
            </View>
            <StepButton dir="next" name="다음 주" disabled={query.isPlaceholderData || !data.finished} onPress={() => setWeek(addDays(data.week, 7))} />
          </View>
          {GROUPS.map((g) => (
            <View key={g.title}>
              <Section title={g.title} />
              <MenuCard>
                {g.lines.map((l) => (
                  <InfoRow key={l.key} label={l.label} value={valueOf(l, data.numbers, data.previous)} />
                ))}
              </MenuCard>
            </View>
          ))}
          <View style={{ gap: space.xs }}>
            {data.previous ? <Note>괄호는 앞 주와의 차이예요.</Note> : null}
            {data.numbers.comparableViews != null ? <Note>{`다른 학교 행사 조회는 학교를 비교할 수 있는 조회 ${data.numbers.comparableViews.toLocaleString()}번 중의 숫자예요.`}</Note> : null}
            <Note>한 주는 월요일부터 일요일까지예요. 관리자와 시험 계정은 빼고 세요. 관리자가 바뀌면 지난 숫자도 조금 바뀔 수 있어요.</Note>
          </View>
        </ScrollView>
      )}
    </AdminScreen>
  );
}

/** '12명 (+3)'. 쌓이기 전이거나 저장하지 못한 주는 0이 아니라 '기록 없음' */
function valueOf({ key, unit }: Line, now: WeeklyNumbers, before?: WeeklyNumbers): string {
  const value = now[key];
  if (value == null) return '기록 없음';
  const past = before?.[key];
  const diff = past == null ? undefined : value - past;
  return `${value.toLocaleString()}${unit}${diff === undefined ? '' : ` (${diff > 0 ? '+' : ''}${diff.toLocaleString()})`}`;
}
