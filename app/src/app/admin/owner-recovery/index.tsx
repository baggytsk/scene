import { router } from 'expo-router';
import { useState } from 'react';
import { FlatList } from 'react-native';
import { AdminScreen, useIsAdmin } from '../../../admin/AdminScreen';
import { messageOf } from '../../../api/errors';
import { useClubSearch } from '../../../club/api';
import { REGIONS } from '../../../club/codes';
import { ListLoading } from '../../../ui/blocks';
import { Avatar, Empty, ErrorState, Row, SearchField, useDebounced } from '../../../ui/kit';

/** 동아리 소유자 바꾸기 1: 동아리 찾기 (서비스 관리자, FN-51) */
export default function OwnerRecoveryClubs() {
  const admin = useIsAdmin();
  const [text, setText] = useState('');
  const settled = useDebounced(text.trim());
  // 전체 검색과 같이 두 글자부터
  const q = [...settled].length < 2 ? '' : settled;
  const clubs = useClubSearch({ q }, admin && q !== '');
  return (
    <AdminScreen title="동아리 소유자 바꾸기">
      <SearchField value={text} onChangeText={setText} placeholder="동아리 이름" accessibilityLabel="동아리 이름" maxLength={30} autoCorrect={false} />
      {!q ? (
        <Empty title="동아리를 찾아 주세요">두 글자부터 찾아요. 소유자가 정지됐거나 연락이 끊긴 동아리의 소유자를 바꿔요.</Empty>
      ) : clubs.isPending ? (
        <ListLoading what="동아리를" />
      ) : !clubs.data ? (
        <ErrorState message={messageOf(clubs.error)} onRetry={() => clubs.refetch()} />
      ) : (
        <FlatList
          data={clubs.data.pages.flatMap((p) => p.items ?? [])}
          keyboardShouldPersistTaps="handled"
          keyExtractor={(c) => c.clubId}
          renderItem={({ item }) => (
            <Row
              left={<Avatar name={item.name} />}
              title={item.name}
              sub={[item.school?.name, REGIONS[item.region]].filter(Boolean).join(', ')}
              onPress={() => router.push(`/admin/owner-recovery/${item.clubId}`)}
            />
          )}
          onEndReached={() => clubs.hasNextPage && !clubs.isFetchingNextPage && clubs.fetchNextPage()}
          ListEmptyComponent={<Empty title="찾는 동아리가 없어요" />}
        />
      )}
    </AdminScreen>
  );
}
