import { useQuery } from '@tanstack/react-query';
import { useFocusEffect } from 'expo-router';
import { useCallback, useEffect, useRef, useState } from 'react';
import { AccessibilityInfo, Animated, Easing, Image, StyleSheet, useWindowDimensions, View } from 'react-native';
import { useClubSearch } from '../club/api';
import { useEventWindow } from '../event/api';
import { NO_FILTER, withTab } from '../event/filter';
import { todaySeoul } from '../reservation/seoul';
import { Text } from '../ui/kit';
import { color, radius, space, type } from '../ui/tokens';

type Tile = { key: string; uri: string; /** 동아리 이름. 포스터는 없다 */ name?: string };

/** 로고 목록이 있는 곳. 운영 웹 서버의 폴더라 앱을 새로 내지 않고 더하고 뺀다 */
const WALL_URL = process.env.EXPO_PUBLIC_WALL_URL ?? 'https://thescene.co.kr/wall';

const COLUMNS = 3;
/** 동아리가 이보다 적으면 같은 것이 자꾸 되풀이돼 포스터로 대신한다 */
const MIN_CLUBS = 6;
/** 포스터는 이보다 적으면 벽이 비어 보인다 */
const MIN_POSTERS = 9;
/** 한 번에 까는 수. 너무 많으면 로그인 화면이 무거워진다 */
const MAX_TILES = 60;
/** 포스터를 고르는 기간. 홈과 같아서 홈으로 가면 받은 것을 그대로 쓴다 */
const WALL_DAYS = 42;
const EVENTS = withTab(NO_FILTER, 'event');
/** 1초에 올라가는 거리. 줄마다 조금 달라 한 덩어리로 보이지 않는다 */
const SPEED = [14, 19, 16];
const NAME_LINE = 24;

/**
 * 로그인 화면의 배경. SCENE에 있는 동아리의 대표 사진과, 쓰도록 허락한 동아리의 로고가 천천히 위로 올라간다.
 * 사진이 있는 동아리가 모자라면 지금 올라온 행사 포스터로 대신하고, 그것도 모자라면 그리지 않는다.
 * 꾸밈이라 화면 읽기에는 숨긴다
 */
export function LoginWall() {
  const { width, height } = useWindowDimensions();
  const joined = useClubTiles();
  const allowed = useAllowedLogos();
  // 둘 다 알기 전에는 그리지 않는다. 이미 SCENE에 있는 동아리는 로고를 또 넣지 않는다
  const clubs = joined && allowed ? [...joined, ...allowed.filter((a) => !joined.some((j) => plain(j.name) === plain(a.name)))].slice(0, MAX_TILES) : undefined;
  const posters = usePosterTiles(clubs !== undefined && clubs.length < MIN_CLUBS);
  const tiles = clubs && clubs.length >= MIN_CLUBS ? clubs : posters.length >= MIN_POSTERS ? posters : [];
  const ready = tiles.length > 0;
  const shown = useRef(new Animated.Value(0)).current;
  const moving = useMoving();
  useEffect(() => {
    if (ready) Animated.timing(shown, { toValue: 1, duration: 600, useNativeDriver: true }).start();
  }, [ready, shown]);
  if (!ready) return null;
  const wall = height * 0.5;
  const w = (width - space.sm * (COLUMNS - 1)) / COLUMNS;
  return (
    <Animated.View pointerEvents="none" accessibilityElementsHidden importantForAccessibility="no-hide-descendants" style={[styles.wall, { height: wall, opacity: shown }]}>
      {SPEED.map((speed, c) => (
        <Column key={speed} tiles={tiles.filter((_t, i) => i % COLUMNS === c)} width={w} wall={wall} speed={speed} start={c / COLUMNS} moving={moving} />
      ))}
      <View style={[StyleSheet.absoluteFill, { experimental_backgroundImage: color.stageFade }]} />
    </Animated.View>
  );
}

/** 한 줄. 같은 묶음을 두 번 이어 그려, 한 묶음만큼 올라가면 처음으로 돌아가도 이어져 보인다 */
function Column({ tiles, width, wall, speed, start, moving }: { tiles: Tile[]; width: number; wall: number; speed: number; /** 처음에 올라가 있는 만큼 (타일 한 칸의 비율) */ start: number; moving: boolean }) {
  const named = !!tiles[0]?.name;
  const step = (named ? width + NAME_LINE : (width * 4) / 3) + space.sm;
  const times = Math.max(1, Math.ceil(wall / (step * tiles.length)));
  const loop = step * tiles.length * times;
  // 한 묶음만큼 올라간 끝에서도 아래가 비지 않을 만큼만 그린다
  const copies = times + Math.ceil((wall + step) / (step * tiles.length));
  const at = useRef(new Animated.Value(0)).current;
  useEffect(() => {
    if (!moving) return;
    at.setValue(0);
    const run = Animated.loop(Animated.timing(at, { toValue: -loop, duration: (loop / speed) * 1000, easing: Easing.linear, useNativeDriver: true }));
    run.start();
    return () => run.stop();
  }, [moving, at, loop, speed]);
  return (
    <Animated.View style={{ width, marginTop: -step * start, transform: [{ translateY: at }] }}>
      {Array.from({ length: copies }, (_, n) =>
        tiles.map((t) => (
          <View key={`${n}-${t.key}`} style={{ height: step }}>
            <Image source={{ uri: t.uri }} style={{ width, height: named ? width : step - space.sm, borderRadius: radius.md }} />
            {t.name ? (
              <Text allowFontScaling={false} style={styles.name} numberOfLines={1}>
                {t.name}
              </Text>
            ) : null}
          </View>
        )),
      )}
    </Animated.View>
  );
}

/** 이름을 견줄 때 띄어쓰기, 점, 대소문자는 보지 않는다 */
const plain = (name = '') => name.toLowerCase().replace(/[^\p{L}\p{N}]/gu, '');

/** 로고를 써도 된다고 한 동아리 (deploy/wall.sh가 올린 목록). 목록이 없거나 늦으면 없는 것으로 친다 */
function useAllowedLogos(): Tile[] | undefined {
  const { data, isError } = useQuery({
    queryKey: ['login-wall'],
    queryFn: async () => {
      const stop = new AbortController();
      const timer = setTimeout(() => stop.abort(), 4000);
      try {
        const res = await fetch(`${WALL_URL}/list.json`, { signal: stop.signal });
        if (!res.ok) return [];
        const list = (await res.json()) as { name: string; image: string }[];
        return list.map((l) => ({ key: l.image, uri: `${WALL_URL}/${l.image}`, name: l.name }));
      } finally {
        clearTimeout(timer);
      }
    },
    retry: false,
    staleTime: Infinity,
  });
  return data ?? (isError ? [] : undefined);
}

/** 대표 사진이 있는 동아리. 다 받기 전에는 undefined (포스터가 나왔다가 바뀌지 않게) */
function useClubTiles(): Tile[] | undefined {
  const { data, hasNextPage, isFetching, isError, fetchNextPage } = useClubSearch({ q: '' });
  const tiles = (data?.pages.flatMap((p) => p.items) ?? []).flatMap((c) => (c.coverPhoto?.thumbUrl ? [{ key: c.clubId, uri: c.coverPhoto.thumbUrl, name: c.name }] : []));
  const more = !!hasNextPage && !isError && tiles.length < MAX_TILES;
  useEffect(() => {
    if (more && !isFetching) void fetchNextPage();
  }, [more, isFetching, fetchNextPage]);
  if (isError) return tiles;
  return !data || more ? undefined : tiles.slice(0, MAX_TILES);
}

function usePosterTiles(enabled: boolean): Tile[] {
  const events = useEventWindow(todaySeoul(), WALL_DAYS, EVENTS, enabled).data?.items;
  // 같은 포스터를 쓰는 행사가 있어 한 장씩만
  return [...new Set((events ?? []).flatMap((e) => (e.posterThumbnailUrl ? [e.posterThumbnailUrl] : [])))].slice(0, MIN_POSTERS * 2).map((uri) => ({ key: uri, uri }));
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
  wall: { position: 'absolute', top: 0, left: 0, right: 0, overflow: 'hidden', flexDirection: 'row', gap: space.sm, alignItems: 'flex-start' },
  name: { ...type.tiny, height: NAME_LINE, lineHeight: NAME_LINE, textAlign: 'center', color: color.onPrimary },
});
