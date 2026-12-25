import { useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../api/errors';
import { confirmBlock } from '../report/ReportMenu';
import { useReport, useSetBlock } from '../report/api';
import { REASONS, TARGETS, type ReportReason, type ReportTarget } from '../report/labels';
import { Finished, RadioCard } from '../ui/blocks';
import { Button, Empty, ErrorText, Field, Header, Note, Screen, Section, goBack, notify } from '../ui/kit';
import { space } from '../ui/tokens';

/** 신고하기: 사유 → 설명 → 접수 (FN-7) */
export default function Report() {
  const { type, id, clubId, userId } = useLocalSearchParams<{ type: ReportTarget; id: string; clubId?: string; userId?: string }>();
  const report = useReport();
  const block = useSetBlock();
  const [reason, setReason] = useState<ReportReason>();
  const [detail, setDetail] = useState('');

  if (!id || !(type in TARGETS)) {
    return (
      <Screen>
        <Header title="신고하기" />
        <Empty title="신고할 내용을 찾지 못했어요" />
      </Screen>
    );
  }
  if (report.isSuccess) {
    const doBlock = async () => {
      if (!userId || !(await confirmBlock())) return;
      block.mutate({ userId, on: true }, { onError: (e) => notify('차단하지 못했어요', messageOf(e)) });
    };
    return (
      <Screen footer={<Button label="확인" onPress={goBack} />}>
        <Header title="신고하기" />
        <Finished
          title="신고가 접수됐어요"
          action={userId ? block.isSuccess ? <Button variant="secondary" label="차단했어요" onPress={() => undefined} disabled /> : <Button variant="secondary" label="이 회원 차단하기" onPress={doBlock} busy={block.isPending} /> : undefined}
        >
          24시간 안에 확인할게요.
        </Finished>
      </Screen>
    );
  }

  const needsDetail = reason === 'OTHER';
  const submit = () => reason && report.mutate({ targetType: type, targetId: id, clubId: type === 'USER' ? clubId : undefined, reason, detail: detail.trim() || undefined });
  const fieldError = report.error instanceof ApiError ? report.error.fieldError('detail') : undefined;
  return (
    <Screen footer={<Button label="신고하기" onPress={submit} busy={report.isPending} disabled={!reason || (needsDetail && !detail.trim())} />}>
      <Header title={`${TARGETS[type]} 신고`} />
      <ScrollView keyboardShouldPersistTaps="handled" showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: space.lg, paddingBottom: space.xl }}>
        <View style={{ gap: space.sm }}>
          <Section title="신고 사유를 골라주세요" />
          <Note>신고한 사람은 상대에게 알려지지 않아요</Note>
          {(Object.keys(REASONS) as ReportReason[]).map((r) => (
            <RadioCard key={r} title={REASONS[r]} on={reason === r} onPress={() => setReason(r)} />
          ))}
        </View>
        <Field label={needsDetail ? '설명' : '설명 (선택)'} placeholder="어떤 점이 문제인지 적어 주세요" value={detail} onChangeText={setDetail} maxLength={500} multiline error={fieldError} />
        <ErrorText>{report.error && !fieldError ? messageOf(report.error) : undefined}</ErrorText>
      </ScrollView>
    </Screen>
  );
}
