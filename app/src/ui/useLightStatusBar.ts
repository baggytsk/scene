import { useFocusEffect, useNavigation } from 'expo-router';
import { useCallback } from 'react';

/**
 * 어두운 사진이나 검은 바탕이 위 끝까지 차는 화면에서 시계 글자를 희게. 다른 화면으로 가면 되돌린다.
 * 글자색은 스택 화면의 옵션이라, 탭 안의 화면은 탭을 담은 화면에 준다
 */
export function useLightStatusBar(light = true, tab = false) {
  const navigation = useNavigation();
  useFocusEffect(
    useCallback(() => {
      const target = tab ? navigation.getParent() : navigation;
      target?.setOptions({ statusBarStyle: light ? 'light' : 'dark' } as object);
      return () => target?.setOptions({ statusBarStyle: 'dark' } as object);
    }, [navigation, tab, light]),
  );
}
