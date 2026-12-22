import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { GENRES, genreCodes } from '../club/codes';
import { Button, Chip, Label, Sheet } from '../ui/kit';
import { space } from '../ui/tokens';
import type { EventFilter } from './api';
import { EVENT_KINDS, kindCodes } from './codes';

export const NO_FILTER: EventFilter = { kinds: [], genres: [] };

export const toggled = <T,>(list: T[], item: T) => (list.includes(item) ? list.filter((x) => x !== item) : [...list, item]);

/** S-28 필터: 형태 · 장르 여러 개 (지역은 서버에 없다). '적용'을 눌러야 바뀐다 */
export function FilterSheet({ filter, onApply, onClose }: { filter: EventFilter; onApply: (filter: EventFilter) => void; onClose: () => void }) {
  const [draft, setDraft] = useState(filter);
  return (
    <Sheet title="필터" onClose={onClose}>
      <ScrollView style={{ flexGrow: 0 }} contentContainerStyle={{ gap: space.lg }}>
        <View style={{ gap: space.sm }}>
          <Label>형태</Label>
          <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: space.sm }}>
            {kindCodes.map((k) => (
              <Chip key={k} label={EVENT_KINDS[k]} on={draft.kinds.includes(k)} onPress={() => setDraft((d) => ({ ...d, kinds: toggled(d.kinds, k) }))} />
            ))}
          </View>
        </View>
        <View style={{ gap: space.sm }}>
          <Label>장르</Label>
          <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: space.sm }}>
            {genreCodes.map((g) => (
              <Chip key={g} label={GENRES[g]} on={draft.genres.includes(g)} onPress={() => setDraft((d) => ({ ...d, genres: toggled(d.genres, g) }))} />
            ))}
          </View>
        </View>
      </ScrollView>
      <Button label="적용" onPress={() => onApply(draft)} />
      <Button variant="plain" label="초기화" onPress={() => setDraft(NO_FILTER)} />
    </Sheet>
  );
}
