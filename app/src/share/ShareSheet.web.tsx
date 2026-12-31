import { useState } from 'react';
import { Dialog, toast } from '../web/dialog';
import { Icon } from '../web/Icon';
import { canShareToKakao, shareToKakao } from './kakaoShare';
import { shareLink } from './shareLink';

const WHAT = {
  EVENT: { title: '행사 공유하기', message: '링크를 받은 사람이 행사 정보를 볼 수 있어요.' },
  CLUB: { title: '동아리 공유하기', message: '링크를 받은 사람이 동아리 소개를 볼 수 있어요.' },
};

/** 웹 공유 모달: 링크 복사, 카카오톡은 행사만, 기기 공유 창 */
export function ShareSheet({ what = 'EVENT', title, url, onClose }: { what?: keyof typeof WHAT; title: string; url: string; onClose: () => void }) {
  const [copied, setCopied] = useState(false);
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(url);
      setCopied(true);
      toast('링크를 복사했어요');
    } catch {
      toast('링크를 복사하지 못했어요');
    }
  };
  const leave = (share: (title: string, url: string) => Promise<void>) => () => {
    onClose();
    void share(title, url);
  };
  return (
    <Dialog title={WHAT[what].title} message={WHAT[what].message} onClose={onClose}>
      <div style={{ flex: '1 1 100%', minWidth: 0 }}>
        <div className="share-url">
          <span>{url}</span>
          <button className="smallbtn" type="button" onClick={() => void copy()}>
            <Icon name={copied ? 'check' : 'copy'} size={16} />
            {copied ? '복사했어요' : '링크 복사'}
          </button>
        </div>
        <div className="comment-menu">
          {what === 'EVENT' && canShareToKakao ? (
            <button className="menu-row" type="button" onClick={leave(shareToKakao)}>
              <span className="menu-main"><b>카카오톡으로 보내기</b></span>
            </button>
          ) : null}
          <button className="menu-row" type="button" onClick={leave(shareLink)}>
            <span className="menu-main"><b>다른 앱으로 보내기</b></span>
          </button>
          <button className="menu-row" type="button" onClick={onClose}>
            <span className="menu-main"><b>닫기</b></span>
          </button>
        </div>
      </div>
    </Dialog>
  );
}
