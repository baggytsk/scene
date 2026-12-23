import { useLocalSearchParams } from 'expo-router';
import { useMemo, useState } from 'react';
import { SectionList } from 'react-native';
import { messageOf } from '../../../api/errors';
import { useMembers, type Member } from '../../../club/api';
import { Avatar, Empty, ErrorText, Header, IconButton, Row, Screen, SearchField, Section } from '../../../ui/kit';

/** S-40 부원 목록. 서버 순서(소유자 → 역할 만든 순 → 닉네임)대로 역할로 묶는다. 실명은 권한자 응답에만 온다 */
export default function Members() {
  const { clubId } = useLocalSearchParams<{ clubId: string }>();
  const members = useMembers(clubId);
  const [q, setQ] = useState('');
  const [searching, setSearching] = useState(false);
  const toggleSearch = () => {
    setSearching((v) => !v);
    setQ('');
  };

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
      <Header title="부원" right={<IconButton icon={searching ? 'close' : 'search'} name={searching ? '검색 닫기' : '부원 검색'} onPress={toggleSearch} />} />
      {searching ? <SearchField autoFocus value={q} onChangeText={setQ} placeholder="이름 검색" accessibilityLabel="부원 검색" /> : null}
      <ErrorText>{members.error ? messageOf(members.error) : undefined}</ErrorText>
      <SectionList
        sections={sections}
        keyExtractor={(m) => m.userId}
        renderSectionHeader={({ section }) => (
          <Section title={section.title} />
        )}
        renderItem={({ item }) => (
          <Row left={<Avatar uri={item.profilePhotoThumbUrl} name={item.nickname} />} title={item.realName ? `${item.nickname} (${item.realName})` : item.nickname} sub={[item.owner ? '소유자' : item.role.name, item.bio].filter(Boolean).join(', ')} />
        )}
        ListEmptyComponent={members.isPending ? <Empty>불러오는 중…</Empty> : <Empty>찾는 부원이 없어요</Empty>}
        stickySectionHeadersEnabled={false}
        keyboardShouldPersistTaps="handled"
      />
    </Screen>
  );
}
