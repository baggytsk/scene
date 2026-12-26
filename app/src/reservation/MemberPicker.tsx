import { useMemo, useState } from 'react';
import { FlatList, Modal, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { messageOf } from '../api/errors';
import { useMembers, type Member } from '../club/api';
import { memberRole } from '../club/members';
import { Button, Empty, ErrorText, Picked, Row, SearchField, Sub, Title } from '../ui/kit';
import { color, space } from '../ui/tokens';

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
  initial: Member[];
  onDone: (picked: Member[]) => void;
  onClose: () => void;
}) {
  const members = useMembers(clubId, multiple);
  const [q, setQ] = useState('');
  const [picked, setPicked] = useState<Member[]>(initial);
  const word = q.trim().toLowerCase();
  const list = useMemo(
    () =>
      (members.data?.items ?? []).filter(
        (m) => !exclude.includes(m.userId) && (!word || m.nickname.toLowerCase().includes(word)),
      ),
    [members.data, exclude, word],
  );
  const isOn = (m: Member) => picked.some((p) => p.userId === m.userId);

  const toggle = (m: Member) => {
    if (!multiple) {
      onDone([m]);
      return;
    }
    setPicked((now) => (isOn(m) ? now.filter((p) => p.userId !== m.userId) : now.length >= max ? now : [...now, m]));
  };

  return (
    <Modal visible={visible} animationType="slide" onRequestClose={onClose} onShow={() => setPicked(initial)}>
      <SafeAreaView style={{ flex: 1, backgroundColor: color.bg }}>
        <View style={{ flex: 1, paddingHorizontal: space.page, paddingTop: space.lg, gap: space.md, maxWidth: 480, width: '100%', alignSelf: 'center' }}>
          <Title>{title}</Title>
          <SearchField
            value={q}
            onChangeText={setQ}
            placeholder="닉네임 찾기"
            accessibilityLabel="닉네임 찾기"
          />
          {multiple ? <Sub>{`${picked.length}명 고름, 최대 ${max}명`}</Sub> : null}
          <ErrorText>{members.error ? messageOf(members.error) : undefined}</ErrorText>
          <FlatList
            data={list}
            keyExtractor={(m) => m.userId}
            keyboardShouldPersistTaps="handled"
            renderItem={({ item }) => (
              <Row
                title={item.nickname}
                sub={memberRole(item)}
                right={multiple ? <Picked on={isOn(item)} /> : undefined}
                onPress={() => toggle(item)}
              />
            )}
            ListEmptyComponent={<Empty>{members.isPending ? '불러오는 중…' : '고를 부원이 없어요'}</Empty>}
          />
          {multiple ? <Button label="고르기" onPress={() => onDone(picked)} /> : null}
          <Button variant="plain" label="닫기" onPress={onClose} />
        </View>
      </SafeAreaView>
    </Modal>
  );
}
