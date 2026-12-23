import { useLocalSearchParams } from 'expo-router';
import { Timetable } from '../../../../../../reservation/Timetable';

/** 공간 하나의 시간표 (알림 · 링크로 바로 올 때) */
export default function SpaceTimetable() {
  const { clubId, resourceId, date } = useLocalSearchParams<{ clubId: string; resourceId: string; date?: string }>();
  return <Timetable key={resourceId} clubId={clubId} resourceId={resourceId} date={date} />;
}
