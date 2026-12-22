import { useState } from 'react';
import { Image, ScrollView, View } from 'react-native';
import { Text } from '../ui/kit';
import { color, radius, space, type } from '../ui/tokens';

/** 포스터 넘기기. 세로 · 가로 포스터가 잘리지 않게 자리 안에 맞춘다 */
export function PosterPager({ posters, title }: { posters: { photoId: string; url: string }[]; title: string }) {
  const [width, setWidth] = useState(0);
  const [page, setPage] = useState(0);
  if (!posters.length) return null;
  return (
    <View onLayout={(e) => setWidth(e.nativeEvent.layout.width)} style={{ borderRadius: radius.lg, overflow: 'hidden', backgroundColor: color.fillStrong }}>
      <ScrollView
        horizontal
        pagingEnabled
        showsHorizontalScrollIndicator={false}
        scrollEventThrottle={32}
        onScroll={(e) => width && setPage(Math.round(e.nativeEvent.contentOffset.x / width))}
      >
        {posters.map((p, i) => (
          <Image
            key={p.photoId}
            source={{ uri: p.url }}
            resizeMode="contain"
            accessibilityLabel={`${title} 포스터 ${i + 1} / ${posters.length}`}
            style={{ width, height: width }}
          />
        ))}
      </ScrollView>
      {posters.length > 1 ? (
        <View style={{ position: 'absolute', right: space.md, bottom: space.md, backgroundColor: color.scrim, borderRadius: radius.pill, paddingHorizontal: space.md, paddingVertical: space.xs }}>
          <Text style={[type.caption, { color: color.onPrimary }]}>{`${page + 1} / ${posters.length}`}</Text>
        </View>
      ) : null}
    </View>
  );
}
