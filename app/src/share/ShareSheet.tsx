import * as Clipboard from 'expo-clipboard';
import { useState } from 'react';
import { View } from 'react-native';
import { Sheet, SheetMenuRow, afterSheet, notify } from '../ui/kit';
import { canShareToKakao, shareToKakao } from './kakaoShare';
import { shareLink } from './shareLink';

/** 행사 공유 (앱): 링크 복사 · 카카오톡 · 휴대폰의 공유 창 */
export function ShareSheet({ title, url, onClose }: { title: string; url: string; onClose: () => void }) {
  const [copied, setCopied] = useState(false);
  const copy = async () => {
    try {
      await Clipboard.setStringAsync(url);
      setCopied(true);
    } catch {
      notify('링크를 복사하지 못했어요', url);
    }
  };
  const leave = (share: (title: string, url: string) => Promise<void>) => () => {
    onClose();
    afterSheet(() => void share(title, url));
  };
  return (
    <Sheet title="행사 공유하기" message="링크를 받은 사람이 행사 정보를 볼 수 있어요." onClose={onClose}>
      <View>
        <SheetMenuRow label={copied ? '링크를 복사했어요' : '링크 복사'} icon={copied ? 'check' : 'copy'} onPress={() => void copy()} />
        {canShareToKakao ? <SheetMenuRow label="카카오톡으로 보내기" onPress={leave(shareToKakao)} /> : null}
        <SheetMenuRow label="다른 앱으로 보내기" onPress={leave(shareLink)} />
        <SheetMenuRow last label="닫기" onPress={onClose} />
      </View>
    </Sheet>
  );
}
