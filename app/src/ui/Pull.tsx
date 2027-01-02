import { useState } from 'react';
import { RefreshControl, type RefreshControlProps } from 'react-native';

/**
 * 당겨서 새로고침. 손으로 당겼을 때만 돌아가는 표시를 보인다.
 * 다른 화면에서 같은 목록을 다시 읽을 때 표시를 켜면, 안 보이던 iOS 화면에는 그 표시가 남는다
 */
export function Pull({ onRefresh, ...rest }: Omit<RefreshControlProps, 'refreshing' | 'onRefresh'> & { onRefresh: () => unknown }) {
  const [pulled, setPulled] = useState(false);
  const pull = async () => {
    setPulled(true);
    try {
      await onRefresh();
    } finally {
      setPulled(false);
    }
  };
  return <RefreshControl {...rest} refreshing={pulled} onRefresh={() => void pull()} />;
}
