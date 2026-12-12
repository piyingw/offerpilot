import assert from 'node:assert/strict';
import test from 'node:test';
import { readResumeFile, renderResume, resumeTemplates } from '../src/resumeMarkdown.js';

test('decodes UTF-8 Markdown without normalizing its body', async () => {
  const body = '\uFEFF  # 简历\r\n\r\n- 使用 Java 和 MySQL 😀\r\n';
  assert.equal(await readResumeFile(new File([body], 'resume.md')), body);
  for (const file of [new File([''], 'x.md'),new File(['a'], 'x.pdf'),new File([Uint8Array.from([255])], 'x.md'),new File(['字'.repeat(16001)],'x.markdown')]) {
    await assert.rejects(readResumeFile(file));
  }
});
test('renders common Markdown sections, not active HTML, links or pictures', () => {
  const html=renderResume('\uFEFF# 姓名\n\n## 自定义段落\n- **项目**\n\n<img src="https://example.invalid/a">\n\n![说明](https://example.invalid/b) [外链](https://example.invalid/c)');
  assert.match(html, /<h1>姓名<\/h1>/);
  assert.match(html, /<h2>自定义段落<\/h2>/);
  assert.match(html, /<strong>项目<\/strong>/);
  assert.doesNotMatch(html, /<(img|a|script)\b/);
  assert.match(html, /说明/);
});
test('three starters each lead with the appropriate section', () => {
  assert.deepEqual(resumeTemplates.map(t=>t.body.match(/^## (.+)$/m)[1]), ['教育背景','项目经历','实习经历']);
});
