import { createContext, useContext, useEffect, useLayoutEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { PanResponder, Platform, ScrollView, View, type ScrollViewProps } from 'react-native';
import Animated from 'react-native-reanimated';
import { color, radius, space } from './tokens';

/** 끄는 중인 줄. dy는 손가락이 움직인 거리, to는 지금 놓으면 들어갈 자리 */
type Drag = { key: string; from: number; to: number; dy: number };

export const HANDLE_WIDTH = 44;
/** 끄는 줄의 바탕이 글자와 손잡이 밖으로 나가는 만큼. 글자 자리는 그대로다 */
const OUTSET = space.md;

const HoldScroll = createContext<(held: boolean) => void>(() => undefined);

/** DragList를 담는 스크롤. 줄을 끄는 동안에는 화면이 같이 움직이지 않게 멈춘다. 끄는 줄의 바탕이 잘리지 않게 양옆으로 조금 넓다 */
export function DragScroll(props: ScrollViewProps) {
  const [held, setHeld] = useState(false);
  return (
    <HoldScroll.Provider value={setHeld}>
      <ScrollView {...props} style={[{ marginHorizontal: -OUTSET }, props.style]} contentContainerStyle={[{ paddingHorizontal: OUTSET }, props.contentContainerStyle]} scrollEnabled={!held} />
    </HoldScroll.Provider>
  );
}

/**
 * 오른쪽 줄 손잡이를 잡고 끌어서 순서를 바꾸는 목록. 손을 떼면 onReorder를 한 번 부른다.
 * 화면 낭독은 손잡이의 동작(위로 · 아래로 옮기기)으로, 웹 키보드는 위아래 화살표로 옮긴다
 */
export function DragList<T>({ items, keyOf, nameOf, render, onReorder, off }: { items: readonly T[]; keyOf: (item: T) => string; nameOf: (item: T) => string; render: (item: T) => ReactNode; /** 저장이 실패하면 던진다: 원래 순서로 돌아간다 */ onReorder: (items: T[]) => unknown; /** 손잡이 없이 보기만 */ off?: boolean }) {
  // 놓은 뒤 서버 답이 올 때까지 옮긴 순서로 보인다
  const [moved, setMoved] = useState<string[]>();
  const [drag, setDrag] = useState<Drag | null>(null);
  const hold = useContext(HoldScroll);
  const heights = useRef(new Map<string, number>()).current;
  const keys = items.map(keyOf).join('\n');
  useEffect(() => setMoved(undefined), [keys]);
  const shown = moved ? [...items].sort((a, b) => moved.indexOf(keyOf(a)) - moved.indexOf(keyOf(b))) : [...items];

  const put = (from: number, to: number) => {
    if (from === to || to < 0 || to >= shown.length) return;
    const next = [...shown];
    next.splice(to, 0, ...next.splice(from, 1));
    setMoved(next.map(keyOf));
    void Promise.resolve(onReorder(next)).catch(() => setMoved(undefined));
  };
  const heightAt = (i: number) => heights.get(keyOf(shown[i])) ?? 0;
  const aim = (from: number, dy: number) => {
    let to = from;
    let passed = 0;
    const step = dy > 0 ? 1 : -1;
    while (to + step >= 0 && to + step < shown.length && Math.abs(dy) > passed + heightAt(to + step) / 2) {
      to += step;
      passed += heightAt(to);
    }
    return to;
  };

  return (
    <View>
      {shown.map((item, i) => {
        const key = keyOf(item);
        const mine = drag?.key === key;
        let y = 0;
        if (drag && mine) y = drag.dy;
        else if (drag && i > drag.from && i <= drag.to) y = -heightAt(drag.from);
        else if (drag && i < drag.from && i >= drag.to) y = heightAt(drag.from);
        return (
          <Animated.View
            key={key}
            onLayout={(e) => heights.set(key, e.nativeEvent.layout.height)}
            style={[
              { flexDirection: 'row', alignItems: 'center', borderBottomWidth: 1, borderBottomColor: color.line, transform: [{ translateY: y }] },
              // 비켜 주는 줄만 미끄러진다. 놓는 순간에는 자리가 이미 바뀌어 있어 움직이지 않는다
              { transitionProperty: 'transform', transitionDuration: drag && !mine ? 160 : 0 },
              mine && { zIndex: 1, marginHorizontal: -OUTSET, paddingHorizontal: OUTSET, backgroundColor: color.fill, borderRadius: radius.md, borderBottomColor: 'transparent' },
            ]}
          >
            <View style={{ flex: 1, minWidth: 0 }}>{render(item)}</View>
            {off || items.length < 2 ? null : (
              <Handle
                name={nameOf(item)}
                first={i === 0}
                last={i === shown.length - 1}
                onStep={(by) => put(i, i + by)}
                onStart={() => {
                  hold(true);
                  setDrag({ key, from: i, to: i, dy: 0 });
                }}
                onMove={(dy) => setDrag({ key, from: i, to: aim(i, dy), dy })}
                onDrop={(dy) => {
                  hold(false);
                  setDrag(null);
                  put(i, aim(i, dy));
                }}
                onCancel={() => {
                  hold(false);
                  setDrag(null);
                }}
              />
            )}
          </Animated.View>
        );
      })}
    </View>
  );
}

type HandleProps = { name: string; first: boolean; last: boolean; onStep: (by: 1 | -1) => void; onStart: () => void; onMove: (dy: number) => void; onDrop: (dy: number) => void; onCancel: () => void };

/** 가로줄 세 개 손잡이 */
function Handle(props: HandleProps) {
  const now = useRef(props);
  useLayoutEffect(() => {
    now.current = props;
  });
  const pan = useMemo(
    () =>
      PanResponder.create({
        onStartShouldSetPanResponder: () => true,
        onMoveShouldSetPanResponder: () => true,
        // 끄는 동안 목록이 스크롤되지 않게 놓지 않는다
        onPanResponderTerminationRequest: () => false,
        onShouldBlockNativeResponder: () => true,
        onPanResponderGrant: () => now.current.onStart(),
        onPanResponderMove: (_, g) => now.current.onMove(g.dy),
        onPanResponderRelease: (_, g) => now.current.onDrop(g.dy),
        onPanResponderTerminate: () => now.current.onCancel(),
      }),
    [],
  );
  const actions = [...(props.first ? [] : [{ name: 'up', label: '위로 옮기기' }]), ...(props.last ? [] : [{ name: 'down', label: '아래로 옮기기' }])];
  const web =
    Platform.OS === 'web'
      ? ({
          tabIndex: 0,
          onKeyDown: (e: { key: string; preventDefault: () => void }) => {
            if (e.key !== 'ArrowUp' && e.key !== 'ArrowDown') return;
            e.preventDefault();
            props.onStep(e.key === 'ArrowUp' ? -1 : 1);
          },
        } as object)
      : undefined;
  return (
    <View
      {...pan.panHandlers}
      {...web}
      accessible
      accessibilityRole="button"
      accessibilityLabel={`${props.name} 순서 바꾸기`}
      accessibilityHint={Platform.OS === 'web' ? '위아래 화살표로 옮겨요' : undefined}
      accessibilityActions={actions}
      onAccessibilityAction={(e) => props.onStep(e.nativeEvent.actionName === 'up' ? -1 : 1)}
      style={[{ width: HANDLE_WIDTH, minHeight: 48, alignSelf: 'stretch', alignItems: 'center', justifyContent: 'center' }, Platform.OS === 'web' && ({ cursor: 'grab', touchAction: 'none', userSelect: 'none' } as object)]}
    >
      <View pointerEvents="none" style={{ gap: 4 }}>
        {[0, 1, 2].map((n) => (
          <View key={n} style={{ width: 18, height: 2, borderRadius: 1, backgroundColor: color.faint }} />
        ))}
      </View>
    </View>
  );
}
