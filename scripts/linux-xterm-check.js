// 真机/模拟器上的 Linux × xterm 端到端检查（通过 WebView CDP 执行）。
//
// 覆盖：
// - 终端页启动 VM，xterm 收到**原始** ANSI（rawStats.escaped 增加、终端里能看到彩色输出）；
// - exec 的 stdout 也保留原始控制序列（不过滤）；
// - busybox vi 能正常编辑并保存（全屏程序依赖 terminal）。
(async () => {
  const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
  const out = { steps: [] };
  const step = (name, value) => {
    out.steps.push({ name, value });
    return value;
  };

  location.hash = '#/terminal';
  for (let i = 0; i < 50 && !window.__linuxPlayground; i += 1) await sleep(200);
  const pg = window.__linuxPlayground;
  if (!pg) return { ok: false, error: 'no __linuxPlayground hook (page not ready?)' };

  try {
    const boot = await step('boot', await pg.boot());
    if (!boot.running) return { ok: false, error: 'boot not running', out };

    // 清理上次测试可能留下的半截命令行 / 前台程序（包括还开着的 vi）
    try {
      await pg.sendKey('ctrl+c');
      await sleep(300);
      await pg.sendKey('escape');
      await sleep(300);
      await pg.write(':q!\n');
      await sleep(600);
      await pg.sendKey('ctrl+c');
    } catch (e) {
      /* ignore */
    }
    await pg.write('\n');
    await sleep(800);

    // 控制台原始流：写一条带颜色的命令（注意结尾要有**真正的换行**，否则 shell 不执行）
    const before = pg.rawStats;
    await pg.write("printf '\\033[31mRAWRED\\033[0m plain\\n'\n");
    await sleep(2000);
    const after = pg.rawStats;
    step('rawStats', { before, after });

    const termText = pg.getTermLines().join('\n');
    step('termHasRawRed', termText.indexOf('RAWRED') >= 0);
    step('termHasPlain', termText.indexOf('plain') >= 0);
    step('rawEscapedIncreased', after.escaped > before.escaped);

    // exec 也返回原始控制序列
    const execRaw = await pg.exec("printf '\\033[31mEXECRAW\\033[0m\\n'");
    step('execRaw', {
      code: execRaw.code,
      stdout: JSON.stringify(execRaw.stdout),
      hasEsc: execRaw.stdout.indexOf('\u001b') >= 0,
      hasRed: execRaw.stdout.indexOf('EXECRAW') >= 0,
    });

    // vi 全屏编辑（最典型的"需要真终端"的场景）
    // 每次用唯一文件名，避免上一轮留下的文件/vi 会话干扰。
    const viFile = `/tmp/xterm-vi-${Date.now()}.txt`;
    await pg.write(`vi ${viFile}\n`);
    await sleep(2500);
    await pg.write('iHELLO-VI-OK');
    await sleep(800);
    // ESC 要单独发：和后面的 `:` 一起发会被 vi 当成 Alt+: 组合键
    await pg.sendKey('escape');
    await sleep(600);
    await pg.write(':wq\n');
    await sleep(3500);
    const vi = await pg.exec(`cat ${viFile}`);
    step('vi', { code: vi.code, stdout: JSON.stringify(vi.stdout) });
    step('viFile', viFile);

    const ok =
      after.escaped > before.escaped &&
      termText.indexOf('RAWRED') >= 0 &&
      termText.indexOf('plain') >= 0 &&
      execRaw.stdout.indexOf('\u001b') >= 0 &&
      execRaw.stdout.includes('EXECRAW') &&
      vi.code === 0 &&
      vi.stdout.includes('HELLO-VI-OK');
    return { ok, platform: 'android', steps: out.steps };
  } catch (err) {
    return { ok: false, error: String((err && err.message) || err), steps: out.steps };
  }
})();
