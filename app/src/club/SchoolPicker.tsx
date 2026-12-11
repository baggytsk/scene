import { useState } from 'react';
import { FlatList, Modal, TextInput, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { messageOf } from '../api/errors';
import { Button, Empty, ErrorText, Row, Title, colors, useDebounced } from '../ui/kit';
import { useSchools, type School } from './api';
import { REGIONS } from './codes';

/** 학교 고르기. 같은 화면 위에 뜨는 창 (찾기 거르기 · 만들기가 같이 씀). 검색 칸은 위쪽이라 키보드에 안 가린다 */
export function SchoolPicker({ visible, onPick, onClose }: { visible: boolean; onPick: (school: School) => void; onClose: () => void }) {
  const [q, setQ] = useState('');
  const query = useDebounced(q.trim());
  const schools = useSchools(query);
  const items = schools.data?.items ?? [];

  return (
    <Modal visible={visible} animationType="slide" onRequestClose={onClose}>
      <SafeAreaView style={{ flex: 1, backgroundColor: colors.bg }}>
        <View style={{ flex: 1, padding: 24, gap: 12, maxWidth: 480, width: '100%', alignSelf: 'center' }}>
          <Title>학교 고르기</Title>
          <TextInput
            autoFocus
            value={q}
            onChangeText={setQ}
            placeholder="학교 이름 (예: 홍익대)"
            accessibilityLabel="학교 이름"
            style={{ height: 48, borderWidth: 1, borderColor: colors.line, borderRadius: 8, paddingHorizontal: 12, fontSize: 16 }}
          />
          <ErrorText>{schools.error ? messageOf(schools.error) : undefined}</ErrorText>
          <FlatList
            data={items}
            keyExtractor={(s) => s.schoolId}
            keyboardShouldPersistTaps="handled"
            renderItem={({ item }) => <Row title={item.name} sub={REGIONS[item.region]} onPress={() => onPick(item)} />}
            ListEmptyComponent={query ? <Empty>{schools.isFetching ? '찾는 중…' : '맞는 학교가 없어요'}</Empty> : undefined}
          />
          <Button variant="plain" label="닫기" onPress={onClose} />
        </View>
      </SafeAreaView>
    </Modal>
  );
}
