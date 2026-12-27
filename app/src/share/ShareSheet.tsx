import * as Clipboard from 'expo-clipboard';
import { useState } from 'react';
import { View } from 'react-native';
import { Sheet, SheetMenuRow, afterSheet, notify } from '../ui/kit';
import { canShareToKakao, shareToKakao } from './kakaoShare';
import { shareLink } from './shareLink';

const WHAT = {
  EVENT: { title: '행사 공유하기', message: '링크를 받은 사람이 행사 정보를 볼 수 있어요.' },
  CLUB: { title: '동아리 공유하기', message: '링크를 받은 사람이 동아리 소개를 볼 수 있어요.' },
};

/** 공유: 링크 복사 · 휴대폰의 공유 창. 카카오톡은 행사만 */
export function ShareSheet({ what = 'EVENT', title, url, onClose }: { what?: keyof typeof WHAT; title: string; url: string; onClose: () => void }) {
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
    <Sheet {...WHAT[what]} onClose={onClose}>
      <View>
        <SheetMenuRow label={copied ? '링크를 복사했어요' : '링크 복사'} icon={copied ? 'check' : 'copy'} onPress={() => void copy()} />
        {what === 'EVENT' && canShareToKakao ? <SheetMenuRow label="카카오톡으로 보내기" onPress={leave(shareToKakao)} /> : null}
        <SheetMenuRow label="다른 앱으로 보내기" onPress={leave(shareLink)} />
        <SheetMenuRow last label="닫기" onPress={onClose} />
      </View>
    </Sheet>
  );
}
