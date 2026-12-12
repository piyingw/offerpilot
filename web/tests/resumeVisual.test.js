import assert from 'node:assert/strict';
import test from 'node:test';
import { visualResume, replaceResumeField, insertResumeItem, removeResumeItem } from '../src/resumeVisual.js';

test('editing an in-paper field preserves BOM, CRLF and untouched Markdown byte for byte', () => {
  const source='\uFEFF# 姓名\r\n方向 · 城市\r\n\r\n## 项目经历\r\n\r\n- **接口开发**：旧内容\r\n- 保留 `JUnit` 与 [文档][doc]\r\n\r\n[doc]: https://example.invalid';
  const blocks=visualResume(source);
  const name=blocks[0].field;
  assert.equal(name.plain,'姓名');
  assert.equal(replaceResumeField(source,name,'姓名'),source);
  const edited=replaceResumeField(source,name,'林知远 # 开发');
  assert.equal(edited,'\uFEFF# 林知远 \\# 开发'+source.slice(source.indexOf('\r\n')));
  const [changed,untouched]=blocks.find(b=>b.kind==='list').items;
  assert.equal(changed.field.formatted,true);
  assert.equal(untouched.field,null,'reference links remain intact and use source mode for editing');
});
test('edits only the selected list entry and safely treats special characters as plain text', () => {
  const source='## 项目\n\n- 制作界面\n- 编写测试\n\n## 教育\n学校';
  const list=visualResume(source).find(b=>b.kind==='list');
  const field=list.items[0].field;
  const edited=replaceResumeField(source,field,'## 不是标题\n[测试](https://example.invalid)');
  assert.equal(edited,'## 项目\n\n- \\#\\# 不是标题\n  \\[测试\\](https://example.invalid)\n- 编写测试\n\n## 教育\n学校');
  assert.equal(visualResume(edited).filter(b=>b.kind==='heading').length,2);
  assert.equal(removeResumeItem(source,field),'## 项目\n\n- 编写测试\n\n## 教育\n学校');
  assert.equal(insertResumeItem(source,list.anchor,'修复问题'),'## 项目\n\n- 制作界面\n- 编写测试\n- 修复问题\n\n## 教育\n学校');
});
test('supports plain paragraphs and setext headings without rewriting complex Markdown', () => {
  const source='姓名\n====\n\n使用 Java\n完成项目\n\n| 年份 | 学校 |\n| --- | --- |\n| 2026 | 青栈 |\n\n- 父项\n  - 子项\n\n```html\n<script>bad</script>\n```\n';
  const blocks=visualResume(source);
  assert.equal(blocks[1].field.plain,'使用 Java\n完成项目');
  const edited=replaceResumeField(source,blocks[0].field,'新姓名');
  assert.equal(edited,source.replace('姓名','新姓名'));
  assert.deepEqual(blocks.slice(2).map(b=>b.kind),['readonly','readonly','readonly']);
  assert.doesNotMatch(blocks.at(-1).html,/<script>/);
});

test('empty sections can be refilled visually and thematic separators remain literal text', () => {
  const source='## 实习经历\r\n\r\n## 教育背景\r\n学校';
  const [heading]=visualResume(source);
  assert.ok(heading.anchor);
  const edited=insertResumeItem(source,heading.anchor,'--- ---');
  assert.equal(edited,'## 实习经历\r\n\r\n- \\--- ---\r\n\r\n## 教育背景\r\n学校');
  assert.equal(visualResume(edited)[1].items[0].field.plain,'--- ---');
});

test('bare list markers entered as text do not replace or nest resume blocks', () => {
  const paragraph='普通段落';
  const replacement=replaceResumeField(paragraph,visualResume(paragraph)[0].field,'1.');
  assert.equal(visualResume(replacement)[0].field.plain,'1.');
  const source='- 原条目\n- 保留条目';
  const [list]=visualResume(source);
  const edited=replaceResumeField(source,list.items[0].field,'+');
  assert.deepEqual(visualResume(edited)[0].items.map(item=>item.field.plain),['+','保留条目']);
  const inserted=insertResumeItem(source,list.anchor,'1)');
  assert.equal(visualResume(inserted)[0].items.at(-1).field.plain,'1)');
});
