import { router } from 'expo-router';
import { Pressable, View } from 'react-native';
import { Icon, Text } from '../ui/kit';
import { color, radius, size, type } from '../ui/tokens';
import { useUnreadCount } from './api';

/** 알림 종. 안 읽은 알림이 있으면 숫자 (로그인했을 때만 놓는다) */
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
        <View
          style={{
            position: 'absolute',
            top: 4,
            right: 2,
            minWidth: 18,
            height: 18,
            paddingHorizontal: 4,
            borderRadius: radius.pill,
            backgroundColor: color.danger,
            alignItems: 'center',
            justifyContent: 'center',
          }}
        >
          <Text style={[type.micro, { color: color.onPrimary }]}>{count > 99 ? '99+' : String(count)}</Text>
        </View>
      ) : null}
    </Pressable>
  );
}
