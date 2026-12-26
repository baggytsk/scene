import { useMemo, useState } from 'react';
import { FlatList, Modal, ScrollView, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { messageOf } from '../api/errors';
import { useMembers, type Member } from '../club/api';
import { GENRES } from '../club/codes';
import { cohortText, genresText, memberRole } from '../club/members';
import { Button, Chip, Empty, ErrorText, Picked, Row, SearchField, Section, Sub, Title } from '../ui/kit';
import { color, space } from '../ui/tokens';
import { useRecentPartners } from './api';
import { personName } from './codes';

/** 고른 사람. 이미 들어 있던 사람은 이름만 안다 */
export type Person = { userId: string; nickname?: string };

/** 닉네임 · 기수('23' 또는 '23기') · 장르로 찾는다 */
function matches(m: Member, word: string): boolean {
  const cohort = /^(\d+)기?$/.exec(word)?.[1];
  return m.nickname.toLowerCase().includes(word) || (!!cohort && m.cohort === Number(cohort)) || (m.genres ?? []).some((g) => GENRES[g].toLowerCase().includes(word));
}

/**
 * 부원 고르기 (같은 화면 위 창). multiple이면 여럿(최대 max), 아니면 하나를 고르면 바로 닫힌다.
 * exclude는 목록에서 뺄 부원 (담당자 · 나)
 */
export function MemberPicker({
  clubId,
  visible,
  title,
  multiple,
  max = 20,
  exclude,
  initial,
  onDone,
  onClose,
}: {
  clubId: string;
  visible: boolean;
  title: string;
  multiple: boolean;
  max?: number;
  exclude: string[];
  initial: Person[];
  onDone: (picked: Person[]) => void;
  onClose: () => void;
}) {
  const members = useMembers(clubId, multiple);
  const [q, setQ] = useState('');
  const [picked, setPicked] = useState<Person[]>(initial);
  const word = q.trim().toLowerCase();
  const list = useMemo(
    () =>
      (members.data?.items ?? []).filter(
        (m) => !exclude.includes(m.userId) && (!word || matches(m, word)),
      ),
    [members.data, exclude, word],
  );
  // 고를 수 있는 부원과 겹치는 사람만 (나갔거나 나를 차단한 사람은 빠진다)
  const partners = useRecentPartners(clubId, visible && multiple).data?.userIds ?? [];
  const recent = word ? [] : partners.flatMap((id) => list.find((m) => m.userId === id) ?? []);
  const isOn = (m: Person) => picked.some((p) => p.userId === m.userId);

  const toggle = (m: Person) => {
    if (!multiple) {
      onDone([m]);
      return;
    }
    setPicked((now) => (isOn(m) ? now.filter((p) => p.userId !== m.userId) : now.length >= max ? now : [...now, m]));
  };

  const row = (item: Member) => (
    <Row
      key={item.userId}
      title={item.nickname}
      sub={[cohortText(item.cohort), genresText({ genres: item.genres ?? [] }), memberRole(item)].filter(Boolean).join(', ')}
      right={multiple ? <Picked on={isOn(item)} /> : undefined}
      onPress={() => toggle(item)}
    />
  );

  return (
    <Modal visible={visible} animationType="slide" onRequestClose={onClose} onShow={() => setPicked(initial)}>
      <SafeAreaView style={{ flex: 1, backgroundColor: color.bg }}>
        <View style={{ flex: 1, paddingHorizontal: space.page, paddingTop: space.lg, gap: space.md, maxWidth: 480, width: '100%', alignSelf: 'center' }}>
          <Title>{title}</Title>
          <SearchField
            value={q}
            onChangeText={setQ}
            placeholder="닉네임, 기수, 장르"
            accessibilityLabel="닉네임, 기수, 장르로 찾기"
          />
          {multiple ? <Sub>{`${picked.length}명 고름, 최대 ${max}명`}</Sub> : null}
          {multiple && picked.length ? (
            <ScrollView horizontal showsHorizontalScrollIndicator={false} keyboardShouldPersistTaps="handled" style={{ flexGrow: 0, flexShrink: 0 }} contentContainerStyle={{ gap: space.sm }}>
              {picked.map((p) => (
                <Chip key={p.userId} removable label={personName(p)} name={`${personName(p)} 빼기`} onPress={() => toggle(p)} />
              ))}
            </ScrollView>
          ) : null}
          <ErrorText>{members.error ? messageOf(members.error) : undefined}</ErrorText>
          <FlatList
            data={recent.length ? list.filter((m) => !recent.includes(m)) : list}
            keyExtractor={(m) => m.userId}
            keyboardShouldPersistTaps="handled"
            renderItem={({ item }) => row(item)}
            ListHeaderComponent={
              recent.length ? (
                <View>
                  <Section title="최근 함께한 부원" />
                  {recent.map(row)}
                  {list.length > recent.length ? <Section title="다른 부원" /> : null}
                </View>
              ) : undefined
            }
            ListEmptyComponent={recent.length ? undefined : <Empty>{members.isPending ? '불러오는 중…' : '고를 부원이 없어요'}</Empty>}
          />
          {multiple ? <Button label="고르기" onPress={() => onDone(picked)} /> : null}
          <Button variant="plain" label="닫기" onPress={onClose} />
        </View>
      </SafeAreaView>
    </Modal>
  );
}
