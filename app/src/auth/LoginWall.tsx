import { useQuery } from '@tanstack/react-query';
import { useFocusEffect } from 'expo-router';
import { useCallback, useEffect, useRef, useState } from 'react';
import { AccessibilityInfo, Animated, Easing, Image, StyleSheet, useWindowDimensions, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { color, space } from '../ui/tokens';

/** 로고 목록이 있는 곳. 운영 웹 서버의 폴더라 앱을 새로 내지 않고 더하고 뺀다 */
const WALL_URL = process.env.EXPO_PUBLIC_WALL_URL ?? 'https://thescene.co.kr/wall';

/** 로고가 이보다 작아지면 줄 수를 줄인다 */
const SMALLEST = 76;
/** 1초에 흐르는 거리. 줄마다 조금 달라 한 덩어리로 보이지 않는다 */
const SPEED = [12, 16, 10];

/**
 * 로그인 화면의 배경. 로고를 써도 된다고 한 동아리의 로고가 줄마다 서로 반대쪽으로 천천히 흐른다.
 * 허락한 목록에만 있는 것을 보인다: SCENE에 만든 동아리라고 저절로 넣지 않는다.
 * 목록을 받지 못하면 그리지 않는다. 꾸밈이라 화면 읽기에는 숨긴다
 */
export function LoginWall({ height: wall }: { height: number }) {
  const { width } = useWindowDimensions();
  const top = useSafeAreaInsets().top + space.sm;
  const logos = useAllowedLogos();
  const ready = logos.length > 0;
  const shown = useRef(new Animated.Value(0)).current;
  const moving = useMoving();
  useEffect(() => {
    if (ready) Animated.timing(shown, { toValue: 1, duration: 600, useNativeDriver: true }).start();
  }, [ready, shown]);
  const rows = Math.min(SPEED.length, Math.floor((wall - top) / (SMALLEST + space.sm)));
  if (!ready || rows < 1) return null;
  // 한 줄에 로고가 세 개쯤 보이게
  const logo = Math.floor(Math.min((wall - top) / rows - space.sm, width * 0.29));
  return (
    <Animated.View pointerEvents="none" accessibilityElementsHidden importantForAccessibility="no-hide-descendants" style={[styles.wall, { height: wall, paddingTop: top, opacity: shown }]}>
      {SPEED.slice(0, rows).map((speed, r) => (
        <LogoRow key={speed} logos={shifted(logos, r, rows)} size={logo} width={width} speed={speed} back={r % 2 === 1} moving={moving} />
      ))}
      <View style={[StyleSheet.absoluteFill, { experimental_backgroundImage: color.stageFade }]} />
    </Animated.View>
  );
}

/** 위아래 줄에 같은 로고가 나란히 놓이지 않게 줄마다 다른 로고부터 시작하고, 가운데 줄은 차례도 거꾸로 둔다 */
const shifted = (logos: string[], row: number, rows: number) => {
  const from = Math.floor((logos.length * row) / rows);
  const line = [...logos.slice(from), ...logos.slice(0, from)];
  return row % 2 ? line.reverse() : line;
};

/** 한 줄. 같은 묶음을 이어 그려, 한 묶음만큼 흐르고 처음으로 돌아가도 이어져 보인다 */
function LogoRow({ logos, size, width, speed, back, moving }: { logos: string[]; size: number; width: number; speed: number; /** 오른쪽으로 흐른다 */ back: boolean; moving: boolean }) {
  const step = size + space.lg;
  const loop = step * logos.length;
  const copies = 1 + Math.ceil((width + step) / loop);
  const at = useRef(new Animated.Value(0)).current;
  useEffect(() => {
    if (!moving) return;
    at.setValue(0);
    const run = Animated.loop(Animated.timing(at, { toValue: 1, duration: (loop / speed) * 1000, easing: Easing.linear, useNativeDriver: true }));
    run.start();
    return () => run.stop();
  }, [moving, at, loop, speed]);
  const translateX = at.interpolate({ inputRange: [0, 1], outputRange: back ? [-loop, 0] : [0, -loop] });
  return (
    <Animated.View style={[styles.row, { marginLeft: back ? -step / 2 : -step / 5, transform: [{ translateX }] }]}>
      {Array.from({ length: copies }, (_, n) =>
        logos.map((uri) => (
          <View key={`${n}-${uri}`} style={[styles.logo, { width: size, height: size, borderRadius: size / 2 }]}>
            <Image source={{ uri }} style={[StyleSheet.absoluteFill, styles.picture]} />
          </View>
        )),
      )}
    </Animated.View>
  );
}

/** 로고를 써도 된다고 한 동아리 (deploy/wall.sh가 올린 목록). 목록이 없거나 늦으면 없는 것으로 친다 */
function useAllowedLogos(): string[] {
  const { data } = useQuery({
    queryKey: ['login-wall'],
    queryFn: async () => {
      const stop = new AbortController();
      const timer = setTimeout(() => stop.abort(), 4000);
      try {
        const res = await fetch(`${WALL_URL}/list.json`, { signal: stop.signal });
        if (!res.ok) return [];
        const list = (await res.json()) as { image: string }[];
        return list.map((l) => `${WALL_URL}/${l.image}`);
      } finally {
        clearTimeout(timer);
      }
    },
    retry: false,
    staleTime: Infinity,
  });
  return data ?? [];
}

/** 이 화면을 보고 있고, 폰에서 '동작 줄이기'를 켜지 않았을 때만 움직인다 */
function useMoving() {
  const [focused, setFocused] = useState(false);
  const [reduced, setReduced] = useState(true);
  useFocusEffect(
    useCallback(() => {
      setFocused(true);
      return () => setFocused(false);
    }, []),
  );
  useEffect(() => {
    void AccessibilityInfo.isReduceMotionEnabled().then(setReduced);
    const sub = AccessibilityInfo.addEventListener('reduceMotionChanged', setReduced);
    return () => sub.remove();
  }, []);
  return focused && !reduced;
}

const styles = StyleSheet.create({
  wall: { position: 'absolute', top: 0, left: 0, right: 0, overflow: 'hidden', gap: space.sm },
  row: { flexDirection: 'row', gap: space.lg },
  /** 로고의 검은 바탕은 화면 바탕에 묻히고, 밝은 바탕의 로고는 모서리만 둥글게 잘린다 */
  logo: { overflow: 'hidden', isolation: 'isolate', backgroundColor: color.stage },
  picture: { mixBlendMode: 'lighten' },
});
