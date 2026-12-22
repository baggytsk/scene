import { useEffect, useRef, useState, type ComponentRef } from 'react';
import { Keyboard, TextInput, type NativeScrollEvent, type NativeSyntheticEvent, type ScrollView } from 'react-native';
import { isWeb } from '../auth/tokens';

const GAP = 24;

/**
 * 긴 폼에서 고른 입력 칸이 키보드 · 아래 버튼 뒤로 숨지 않게 스크롤을 맞춘다. 웹은 브라우저가 한다.
 * scrollProps는 ScrollView에, onFocus는 입력 칸마다. typing: 키보드가 떠 있음 (아래 버튼을 숨길 때)
 */
export function useFormScroll() {
  const ref = useRef<ComponentRef<typeof ScrollView>>(null);
  const offset = useRef(0);
  const [typing, setTyping] = useState(false);

  const reveal = () => {
    const input = TextInput.State.currentlyFocusedInput();
    const scroll = ref.current?.getNativeScrollRef();
    if (!input || !scroll) return;
    scroll.measureInWindow((_x, top, _w, height) => {
      input.measureInWindow((_ix, y, _iw, h) => {
        const under = y + h + GAP - (top + height);
        const over = top + GAP - y;
        const move = over > 0 ? -over : under > 0 ? Math.min(under, y - top - GAP) : 0;
        if (move !== 0) ref.current?.scrollTo({ y: offset.current + move });
      });
    });
  };

  useEffect(() => {
    if (isWeb) return;
    const shown = Keyboard.addListener('keyboardDidShow', () => {
      setTyping(true);
      // 버튼이 사라져 스크롤 자리가 커진 다음에 잰다
      setTimeout(reveal, 50);
    });
    const hidden = Keyboard.addListener('keyboardDidHide', () => setTyping(false));
    return () => {
      shown.remove();
      hidden.remove();
    };
  }, []);

  return {
    typing,
    toTop: (animated = false) => ref.current?.scrollTo({ y: 0, animated }),
    onFocus: () => {
      // 키보드가 이미 떠 있으면 keyboardDidShow가 오지 않는다
      if (!isWeb) setTimeout(reveal, 100);
    },
    scrollProps: {
      ref,
      scrollEventThrottle: 16,
      onScroll: (e: NativeSyntheticEvent<NativeScrollEvent>) => {
        offset.current = e.nativeEvent.contentOffset.y;
      },
    },
  };
}
