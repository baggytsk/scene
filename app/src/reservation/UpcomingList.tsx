import { router } from 'expo-router';
import { useState } from 'react';
import { View } from 'react-native';
import { Badge, Button, Row, Sub } from '../ui/kit';
import { STATUSES } from './codes';
import type { Upcoming } from './api';
import { rangeLabel } from './seoul';

/** 내 다가오는 일정 줄들. 승인 대기는 '승인 대기' 표시. limit을 넘으면 '더 보기' */
export function UpcomingList({ items, showClub, limit }: { items: Upcoming[]; showClub: boolean; limit?: number }) {
  const [all, setAll] = useState(false);
  const shown = limit && !all ? items.slice(0, limit) : items;
  if (items.length === 0) {
    return <Sub>다가오는 예약이 없어요</Sub>;
  }
  return (
    <View>
      {shown.map(({ reservation: r, club, resourceName }) => (
        <Row
          key={r.reservationId}
          title={`${showClub ? `${club.name} · ` : ''}${resourceName}`}
          sub={`${rangeLabel(r.startsAt, r.endsAt)}${r.memo ? ` · ${r.memo}` : ''}`}
          right={r.status === 'PENDING' ? <Badge label={STATUSES.PENDING} /> : undefined}
          onPress={() => router.push(`/clubs/${club.clubId}/reservations/${r.reservationId}`)}
        />
      ))}
      {limit && items.length > limit && !all ? (
        <Button variant="plain" label={`${items.length - limit}개 더 보기`} onPress={() => setAll(true)} />
      ) : null}
    </View>
  );
}
