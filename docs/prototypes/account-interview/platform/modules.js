(() => {
  'use strict';
  const esc = input => String(input ?? '').replace(/[&<>"']/g, char => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[char]));
  const button = (action, label, primary = false) => `<button type="button" class="button${primary ? ' primary' : ''}" data-action="${action}">${label}</button>`;
  const link = (page, label) => `<a class="button" href="#${page}">${label} →</a>`;
  const panel = (overline, heading, content) => `<section class="panel stack"><p class="eyebrow">${overline}</p><h2>${heading}</h2>${content}</section>`;

  window.drawModule = (page, state) => {
    const job = esc(state.job || 'Java 后端实习生');
    const resume = esc(state.resume || '后端开发简历');
    const profile = esc(state.profile || '');
    const hasResume = Boolean(state.resume) || !state.empty;
    const publicJob = `<div class="list-item stack"><div class="row"><h3>${job}</h3><span class="pill">虚构岗位</span></div><p class="muted">示例科技 · 杭州 · 实习</p><details><summary>查看完整岗位描述</summary><p>参与订单服务的开发、测试和故障排查。希望你能用 Spring Boot 编写接口，用 MySQL 保存数据，并能解释一次查询的执行计划。</p></details><div class="row">${button('toggle-save', state.saved ? '取消收藏' : '收藏岗位', !state.saved)}${link('match','去做岗位匹配')}</div></div>`;
    const chosen = `<div class="stack"><label class="field">目标岗位<select id="match-job"><option>${job}</option></select></label><label class="field">我的简历<select id="match-resume"><option>${resume}</option></select></label></div>`;
    switch (page) {
      case 'jobs': return panel('岗位发现 ／ 公开岗位', '从岗位本身开始', `<p>搜索与收藏已有账号接口。这里演示把岗位库独立出来，不必先开一场面试。</p>${publicJob}`) + panel('私人列表 ／ 我的收藏', state.saved ? '已收藏的岗位' : '还没有收藏岗位', state.saved ? `<p>${job}</p><p class="muted">取消收藏后，总览和本列表会同步更新。</p>` : '<p class="muted">从公共岗位点击「收藏岗位」，就会在这里看见它。</p>');
      case 'resume': return panel('简历工作区 ／ 可独立访问', hasResume ? '编辑我的简历' : '建立第一份简历', `<p>正式账号版已支持 Markdown 导入、模板和可视化编辑；本原型仅演示保存简历名称后如何返回总览。</p><label class="field">简历名称<input id="resume-input" maxlength="60" value="${hasResume ? resume : ''}" placeholder="例如 Java 后端实习简历"></label><div class="row">${button('resume-save','保存演示简历',true)}${link('match','去做岗位匹配')}</div>`) + panel('预览 ／ 版式示意','研发项目模板','<h3>项目经历</h3><p>示例订单系统：使用 Spring Boot 实现下单接口，使用 MySQL 持久化订单记录。</p><p class="muted">以上正文为固定示例，不代表你的真实简历。</p>');
      case 'match': return panel('岗位匹配 ／ 账号版待接入','把岗位要求与简历证据放在一起',hasResume ? `${chosen}<div>${button('compare',state.matched ? '重新查看示例对照' : '生成示例对照',true)}</div>` : `<p>请先建立一份简历，再比较岗位要求。</p>${link('resume','去建立简历')}`) + (state.matched ? panel('示例报告 ／ 非模型输出','逐条对照',`<div class="list-item"><h3>岗位要求：能使用 Spring Boot 编写接口</h3><p>简历证据：示例订单系统中写到了下单接口。</p><span class="pill">有对应证据</span></div><div class="list-item"><h3>岗位要求：能解释 MySQL 执行计划</h3><p>简历只提到存储订单，未说明执行计划。建议补充真实排查经历；不能仅凭缺少文字判定技能不足。</p><span class="pill">未见直接证据</span></div>${link('materials','准备求职材料')}`) : '');
      case 'materials': return panel('材料工作区 ／ 账号版待接入','为目标岗位准备材料', hasResume ? `<p>材料基于选定的岗位和简历，独立保存，不改写主简历。此处只展示固定范例，不调用模型。</p>${chosen}<div>${button('generate','生成示例求职信',true)}</div>` : `<p>先准备一份简历，再生成针对岗位的材料。</p>${link('resume','去建立简历')}`) + (state.material ? panel('演示材料 ／ 求职信草稿',`${job} · 自荐信`,`<p>招聘团队您好，我希望应聘贵司的${job}岗位。我的项目经历与岗位的接口开发方向有关，随信附上简历，期待进一步交流。</p><p class="muted">请在正式投递前替换为自己的真实经历。</p>`) : '');
      case 'interview': return panel('面试中心 ／ 正式版已接入',state.resumed ? '模拟面试 · 项目经历题' : '选择面试，再选择岗位',state.resumed ? `<p>请讲述一个你参与过的开发项目：你负责任务中的哪一部分？怎样验证改动有效？</p><label class="field">我的回答<textarea id="answer-input" rows="4" maxlength="1200" placeholder="请只输入虚构内容">${esc(state.answer)}</textarea></label><div>${button('save-answer','保存演示回答',true)}</div>` : `<p>正式版支持草稿续答、复盘与人工确认；当前仅体验入口和一题固定问答。</p><p><strong>${job}</strong> · 固定题演示</p><div>${button('continue-interview', state.empty ? '开始演示面试' : '继续演示面试',true)}</div>`);
      case 'growth': return panel('成长与进度 ／ 完整模块待开发','技能成长计划','<p>正式版目前可以在面试复盘中采纳学习任务。这里将来会按技能汇总来源、待办练习和完成记录。</p><span class="pill">结构预览 · 不产生真实任务</span>') + panel('求职跟踪 ／ 待开发','投递进度看板','<p>计划按「准备投递 → 已投递 → 面试中 → 已结束」记录每个岗位的下一步。此功能尚未上线，原型不展示虚构的投递数量或录用结果。</p>');
      case 'account': return panel('个人账号 ／ 正式版已接入','个人资料',`<p>原型只模拟昵称编辑，不处理密码、邮件或真实账户。</p><label class="field">显示昵称<input id="profile-input" maxlength="40" value="${profile}" placeholder="例如 小林"></label><div>${button('profile-save','保存演示昵称',true)}</div>`);
      default: return '';
    }
  };
})();
