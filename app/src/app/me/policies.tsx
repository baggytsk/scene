import * as WebBrowser from 'expo-web-browser';
import { ScrollView } from 'react-native';
import { messageOf } from '../../api/errors';
import { hasPage, useTerms } from '../../auth/terms';
import { Empty, ErrorState, Header, InfoRow, Loading, Screen } from '../../ui/kit';

/** 약관, 정책 전문 보기 */
export default function Policies() {
  const terms = useTerms();
  const items = terms.data?.filter((t) => hasPage(t.url)) ?? [];
  return (
    <Screen>
      <Header title="약관, 정책" />
      {terms.isPending ? (
        <Loading />
      ) : terms.isError ? (
        <ErrorState message={messageOf(terms.error)} onRetry={() => void terms.refetch()} />
      ) : (
        <ScrollView>
          {items.map((t) => (
            <InfoRow key={t.type} label={t.title} onPress={() => void WebBrowser.openBrowserAsync(t.url)} />
          ))}
          {items.length ? null : <Empty title="아직 올라온 약관이 없어요" />}
        </ScrollView>
      )}
    </Screen>
  );
}
