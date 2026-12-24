import { router } from 'expo-router';
import { Pressable, View } from 'react-native';
import { Icon } from '../ui/kit';
import { color, radius, size } from '../ui/tokens';
import { useUnreadCount } from './api';

/** 알림 종. 안 읽은 알림이 있으면 검정 점 (로그인 전에는 전체 공지를 여는 입구라 점이 없다) */
export function Bell() {
  const count = useUnreadCount().data ?? 0;
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={count ? `알림 ${count}개 안 읽음` : '알림'}
      hitSlop={6}
      onPress={() => router.push('/notifications')}
      style={{ width: size.touch, height: size.touch, alignItems: 'center', justifyContent: 'center' }}
    >
      <Icon name="bell" />
      {count ? (
        <View style={{ position: 'absolute', top: 6, right: 6, width: 9, height: 9, borderRadius: radius.pill, backgroundColor: color.primary }} />
      ) : null}
    </Pressable>
  );
}
