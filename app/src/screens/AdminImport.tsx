import { useIsAdmin } from '../admin/AdminScreen';
import { Empty, Header, Screen } from '../ui/kit';

/** 모은 행사 일괄 등록은 PC 웹에서만 한다 (AdminImport.web.tsx) */
export default function AdminImport() {
  const admin = useIsAdmin();
  return (
    <Screen>
      <Header title="행사 일괄 등록" />
      {admin ? <Empty title="PC 웹에서 열어 주세요">시트와 바뀐 내용을 넓은 화면에서 확인해야 해요.</Empty> : <Empty title="볼 수 없는 화면이에요" />}
    </Screen>
  );
}
