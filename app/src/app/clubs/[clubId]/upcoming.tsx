import { useState } from 'react';
import { ScrollView } from 'react-native';
import { messageOf } from '../../../api/errors';
import { useClubSchedule, usePosts } from '../../../board/api';
import { useBoard } from '../../../board/useBoard';
import { UpcomingRow, upcomingOf } from '../../../club/upcoming';
import { useEventsOfClub } from '../../../event/api';
import { EventRow } from '../../../event/EventRow';
import { seoulDate } from '../../../reservation/seoul';
import { ListLoading } from '../../../ui/blocks';
import { Empty, ErrorState, Header, Screen, Segmented, goBackOr } from '../../../ui/kit';
import { space } from '../../../ui/tokens';

const KINDS = [
  { value: '전체', label: '전체' },
  { value: '공지', label: '공지' },
  { value: '일정', label: '일정' },
  { value: '행사', label: '행사' },
] as const;

/** S-34F 다가오는 것 모두 보기: 고정 공지 · 일정 · 이 동아리의 공개 행사 */
export default function UpcomingScreen() {
  const { clubId, active, blocked } = useBoard('다가오는 것');
  const [kind, setKind] = useState<(typeof KINDS)[number]['value']>('전체');
  const posts = usePosts(clubId, false, active);
  const schedule = useClubSchedule(clubId);
  const events = useEventsOfClub(clubId);
  if (blocked) return blocked;

  const items = upcomingOf({ pinned: posts.data?.pages[0]?.pinned ?? [], schedule: schedule.data?.items ?? [] }).filter((i) => kind === '전체' || i.kind === kind);
  const shown = kind === '전체' || kind === '행사' ? events.items : [];
  const failed = posts.error ?? schedule.error;
  return (
    <Screen>
      <Header title="다가오는 것" onBack={() => goBackOr('/club')} />
      <Segmented options={KINDS} value={kind} onChange={setKind} />
      {posts.isPending || schedule.isPending ? (
        <ListLoading />
      ) : failed ? (
        <ErrorState message={messageOf(failed)} onRetry={() => void Promise.all([posts.refetch(), schedule.refetch()])} />
      ) : (
        <ScrollView contentContainerStyle={{ paddingBottom: space.xxl }}>
          {items.map((item) => (
            <UpcomingRow key={item.key} clubId={clubId} item={item} />
          ))}
          {shown.map((e) => (
            <EventRow key={e.eventId} event={e} date={seoulDate(e.startsAt)} />
          ))}
          {items.length + shown.length === 0 ? <Empty title="다가오는 것이 없어요">고정 공지나 일정이 생기면 여기에 보여요.</Empty> : null}
        </ScrollView>
      )}
    </Screen>
  );
}
