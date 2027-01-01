import { router } from 'expo-router';
import { useState } from 'react';
import { View } from 'react-native';
import { DateLine, nearDay } from '../ui/blocks';
import { Button, Sub } from '../ui/kit';
import { STATUSES } from './codes';
import type { Upcoming } from './api';
import { seoulDate, timeLabel } from './seoul';

/** 내 다가오는 일정 줄들. 승인 대기는 설명 끝에. limit을 넘으면 '더 보기' */
export function UpcomingList({ items, showClub, limit }: { items: Upcoming[]; showClub: boolean; limit?: number }) {
  const [all, setAll] = useState(false);
  const shown = limit && !all ? items.slice(0, limit) : items;
  if (items.length === 0) {
    return <Sub>다가오는 예약이 없어요</Sub>;
  }
  return (
    <View>
      {shown.map(({ reservation: r, club, resourceName }) => (
        <DateLine
          key={r.reservationId}
          date={nearDay(seoulDate(r.startsAt))}
          title={`${timeLabel(r.startsAt)} ${r.memo || '연습실 예약'}`}
          sub={[showClub && club.name, resourceName, r.status === 'PENDING' && STATUSES.PENDING].filter(Boolean).join(', ')}
          onPress={() => router.push(`/clubs/${club.clubId}/reservations/${r.reservationId}`)}
        />
      ))}
      {limit && items.length > limit && !all ? (
        <Button variant="plain" label={`${items.length - limit}개 더 보기`} onPress={() => setAll(true)} />
      ) : null}
    </View>
  );
}
