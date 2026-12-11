import { useLocalSearchParams } from 'expo-router';
import { useMemo, useState } from 'react';
import { SectionList, Text, TextInput } from 'react-native';
import { messageOf } from '../../../api/errors';
import { useMembers, type Member } from '../../../club/api';
import { Empty, ErrorText, Header, Row, Screen, colors } from '../../../ui/kit';

/** S-40 부원 목록. 서버 순서(소유자 → 역할 만든 순 → 닉네임)대로 역할로 묶는다. 실명은 권한자 응답에만 온다 */
export default function Members() {
  const { clubId } = useLocalSearchParams<{ clubId: string }>();
  const members = useMembers(clubId);
  const [q, setQ] = useState('');

  const sections = useMemo(() => {
    const word = q.trim().toLowerCase();
    const list = (members.data?.items ?? []).filter(
      (m) => !word || m.nickname.toLowerCase().includes(word) || m.realName?.toLowerCase().includes(word),
    );
    const groups = new Map<string, { title: string; data: Member[] }>();
    for (const m of list) {
      const key = m.owner ? 'owner' : m.role.roleId;
      const group = groups.get(key) ?? { title: m.owner ? '소유자' : m.role.name, data: [] };
      group.data.push(m);
      groups.set(key, group);
    }
    return [...groups.values()].map((g) => ({ ...g, title: `${g.title} ${g.data.length}명` }));
  }, [members.data, q]);

  return (
    <Screen>
      <Header title="부원" />
      <TextInput
        value={q}
        onChangeText={setQ}
        placeholder="닉네임 검색"
        accessibilityLabel="부원 검색"
        style={{ height: 44, borderWidth: 1, borderColor: colors.line, borderRadius: 8, paddingHorizontal: 12, fontSize: 16 }}
      />
      <ErrorText>{members.error ? messageOf(members.error) : undefined}</ErrorText>
      <SectionList
        sections={sections}
        keyExtractor={(m) => m.userId}
        renderSectionHeader={({ section }) => (
          <Text style={{ fontSize: 13, fontWeight: '600', color: colors.sub, paddingTop: 16 }}>{section.title}</Text>
        )}
        renderItem={({ item }) => (
          <Row title={item.realName ? `${item.nickname} (${item.realName})` : item.nickname} sub={item.bio} />
        )}
        ListEmptyComponent={members.isPending ? <Empty>불러오는 중…</Empty> : <Empty>찾는 부원이 없어요</Empty>}
        stickySectionHeadersEnabled={false}
        keyboardShouldPersistTaps="handled"
      />
    </Screen>
  );
}
