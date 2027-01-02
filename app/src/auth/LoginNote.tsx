import { Platform } from 'react-native';
import { useGoogleLogin } from '../features';
import { Text } from '../ui/kit';
import { color, type } from '../ui/tokens';

/** 로그인 버튼 아래 안내. 방법이 둘 이상일 때만: 다른 방법으로 들어오면 새 계정이 된다 */
export function LoginNote({ stage }: { /** 검은 바탕 위 */ stage?: boolean }) {
  const google = useGoogleLogin();
  const ios = Platform.OS === 'ios';
  if (!google && !ios) return null;
  return (
    <Text style={[type.note, { color: stage ? color.onStageSub : color.sub, textAlign: 'center' }]}>
      {`로그인 방법마다 계정이 따로 만들어져요.${ios ? '\nApple 로그인은 iPhone에서만 할 수 있어요.' : ''}`}
    </Text>
  );
}
