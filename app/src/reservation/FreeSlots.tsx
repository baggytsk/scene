import { View } from 'react-native';
import { Row, Section } from '../ui/kit';
import { useFreeSlots, type FreeSlot } from './api';
import { rangeLabel } from './seoul';

/** 찬 시간 대신 권하는 가까운 빈 시간. 없거나 읽지 못하면 아무것도 보이지 않는다 */
export function FreeSlots({ clubId, resourceId, startsAt, hours, onPick }: {
  clubId: string;
  resourceId: string;
  startsAt: string;
  hours: number;
  onPick: (slot: FreeSlot) => void;
}) {
  const items = useFreeSlots(clubId, { resourceId, startsAt, hours }).data?.items ?? [];
  if (!items.length) return null;
  return (
    <View>
      <Section title="가까운 빈 시간" />
      {items.map((s) => (
        <Row key={s.resourceId + s.startsAt} title={rangeLabel(s.startsAt, s.endsAt)} sub={s.resourceId === resourceId ? `${s.resourceName}, 같은 공간` : `${s.resourceName}, 같은 시간`} onPress={() => onPick(s)} />
      ))}
    </View>
  );
}
