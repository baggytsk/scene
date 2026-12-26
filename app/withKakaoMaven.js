const { withProjectBuildGradle } = require('expo/config-plugins');

/** 카카오 부품은 카카오 저장소에서 받는다. 다른 부품까지 거기서 찾지 않게 com.kakao로만 좁힌다 */
const REPO = `    maven {
      url 'https://devrepo.kakao.com/nexus/content/groups/public/'
      content { includeGroupByRegex 'com\\\\.kakao.*' }
    }`;

module.exports = (config) =>
  withProjectBuildGradle(config, (c) => {
    if (!c.modResults.contents.includes('devrepo.kakao.com')) {
      const next = c.modResults.contents.replace(/allprojects\s*\{\s*repositories\s*\{/, (m) => `${m}\n${REPO}`);
      if (next === c.modResults.contents) throw new Error('카카오 저장소를 넣을 자리를 찾지 못했습니다');
      c.modResults.contents = next;
    }
    return c;
  });
