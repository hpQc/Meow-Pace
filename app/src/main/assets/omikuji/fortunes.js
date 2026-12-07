(function (global) {
  'use strict';

  const TIER_META = {
    '大吉': {
      key: '大吉',
      romaji: 'DAIKICHI',
      rarity: 'SSR',
      defaultWeight: 14,
      hex: '#ffd666',
      rgb: [1.0, 0.84, 0.36],
      badgeBg: 'linear-gradient(135deg, #fff1b8, #f4b740)',
      badgeText: '#5e2c04'
    },
    '吉': {
      key: '吉',
      romaji: 'KICHI',
      rarity: 'SR+',
      defaultWeight: 22,
      hex: '#ff9d42',
      rgb: [1.0, 0.62, 0.26],
      badgeBg: 'linear-gradient(135deg, #ffd7ad, #f07b22)',
      badgeText: '#4d1f02'
    },
    '中吉': {
      key: '中吉',
      romaji: 'CHŪKICHI',
      rarity: 'SR',
      defaultWeight: 22,
      hex: '#ff6354',
      rgb: [1.0, 0.39, 0.33],
      badgeBg: 'linear-gradient(135deg, #ffc4bd, #d93829)',
      badgeText: '#4a0c07'
    },
    '小吉': {
      key: '小吉',
      romaji: 'SHŌKICHI',
      rarity: 'R+',
      defaultWeight: 18,
      hex: '#57e3b6',
      rgb: [0.34, 0.89, 0.71],
      badgeBg: 'linear-gradient(135deg, #c6faea, #2ca580)',
      badgeText: '#073b2c'
    },
    '末吉': {
      key: '末吉',
      romaji: 'SUEKICHI',
      rarity: 'R',
      defaultWeight: 14,
      hex: '#9bbbf0',
      rgb: [0.61, 0.73, 0.94],
      badgeBg: 'linear-gradient(135deg, #e1ecff, #5c83c4)',
      badgeText: '#13264a'
    },
    '凶': {
      key: '凶',
      romaji: 'KYŌ',
      rarity: 'OMEN',
      defaultWeight: 10,
      hex: '#b07cff',
      rgb: [0.69, 0.49, 1.0],
      badgeBg: 'linear-gradient(135deg, #e6d7ff, #6b43b8)',
      badgeText: '#230d4f'
    }
  };

  const TIER_ORDER = ['大吉', '吉', '中吉', '小吉', '末吉', '凶'];

  const FORTUNE_POOL = {
    '大吉': [
      {
        poem: '旭日东升照九霄，春风入户百花娇。',
        meaning: '如朝阳破晓、春风拂面，长久以来的积淀将迎来全面绽放，诸事皆得贵人扶持。',
        aspects: {
          '愿望': '如愿以偿，事半功倍',
          '待人': '喜讯临门，必将相见',
          '失物': '不出三日，自会寻回',
          '旅行': '一路顺风，收获颇丰',
          '商卖': '利路广开，财源滚滚',
          '学业': '名列前茅，心想事成',
          '恋爱': '两情相悦，佳偶天成',
          '健康': '神清气爽，无病无忧'
        }
      },
      {
        poem: '龙跃深潭化彩云，千山万水尽通津。',
        meaning: '困顿已散，时运正盛。勇于迈出关键一步，前方自有宽阔大道与意想不到的好消息。',
        aspects: {
          '愿望': '全力以赴，必成大器',
          '待人': '远客归来，带来佳音',
          '失物': '往东南方寻，可得',
          '旅行': '宜远行，有良缘相逢',
          '商卖': '果断出击，大获丰利',
          '学业': '灵感泉涌，金榜可期',
          '恋爱': '真挚相待，终成眷属',
          '健康': '元气充沛，渐入佳境'
        }
      },
      {
        poem: '月满华庭清辉盛，桂枝香里报平安。',
        meaning: '内心澄明且运势稳固，不仅自己顺遂，更能惠及身边亲友，正是播种与收获并行的吉时。',
        aspects: {
          '愿望': '渐次圆满，无需多虑',
          '待人': '不日即至，欢聚一堂',
          '失物': '近在眼前，细心即得',
          '旅行': '山水清幽，平安大吉',
          '商卖': '稳中有升，信誉生财',
          '学业': '基础扎实，稳操胜券',
          '恋爱': '温柔相守，甜美如初',
          '健康': '身心调和，安泰无虞'
        }
      }
    ],
    '吉': [
      {
        poem: '和风细雨润芳林，静待花开自成荫。',
        meaning: '运势温和向上，不急不躁按部就班前行，耕耘之处终会结出甘甜果实。',
        aspects: {
          '愿望': '循序渐进，终能达成',
          '待人': '虽稍迟缓，必会赴约',
          '失物': '耐心寻找，有望失而复得',
          '旅行': '平稳顺畅，宜结伴而行',
          '商卖': '守信经营，稳健获利',
          '学业': '勤勉不怠，成绩提升',
          '恋爱': '细水长流，诚意动人',
          '健康': '作息规律，自当康复'
        }
      },
      {
        poem: '竹影摇风清暑气，扁舟顺水过前滩。',
        meaning: '先前悬而未决之事正逐渐明朗，顺应形势而为，自能轻松越过眼前的关卡。',
        aspects: {
          '愿望': '得友相助，可望成真',
          '待人': '捎来音信，后会有期',
          '失物': '置高处或夹层中',
          '旅行': '气候宜人，旅途愉快',
          '商卖': '小试牛刀，利在稳妥',
          '学业': '温故知新，渐露锋芒',
          '恋爱': '坦诚沟通，感情升温',
          '健康': '心宽体健，注意保湿'
        }
      }
    ],
    '中吉': [
      {
        poem: '云开见月分外明，舟行半途风势平。',
        meaning: '迷雾渐散，运势由平转旺。切忌半途松懈，保持专注便能守得云开见月明。',
        aspects: {
          '愿望': '虽有微折，终可实现',
          '待人': '不久将至，莫要心急',
          '失物': '难寻但非全无希望',
          '旅行': '先苦后甜，小心行李',
          '商卖': '审时度势，小有盈余',
          '学业': '补齐短板，方可进步',
          '恋爱': '勿猜疑，多一份包容',
          '健康': '留意休息，勿过劳累'
        }
      },
      {
        poem: '山泉滴石久成池，莫道耕耘未见时。',
        meaning: '眼前的积累看似缓慢，实则正在暗暗蓄力。继续坚持既定方向，后劲十足。',
        aspects: {
          '愿望': '持之以恒，终有回响',
          '待人': '音信先行，人随后至',
          '失物': '问询他人，或有线索',
          '旅行': '近游为佳，平安喜乐',
          '商卖': '薄利多销，切勿贪心',
          '学业': '静心钻研，稳步向前',
          '恋爱': '真诚相伴，水到渠成',
          '健康': '调养脾胃，渐趋康健'
        }
      }
    ],
    '小吉': [
      {
        poem: '微风拂柳泛轻涟，守拙安常即是仙。',
        meaning: '运势平稳，虽无惊天动地之奇遇，但胜在安稳舒心。珍惜日常微小的确幸。',
        aspects: {
          '愿望': '不宜贪大，小愿可成',
          '待人': '或有变动，提前联系',
          '失物': '一时难觅，勿过烦恼',
          '旅行': '短途散心，轻松惬意',
          '商卖': '守成保本，不宜冒进',
          '学业': '脚踏实地，稳中求进',
          '恋爱': '平淡见真，宜小聚谈心',
          '健康': '注意添衣，防微杜渐'
        }
      },
      {
        poem: '松间明月照清流，独步闲庭意自悠。',
        meaning: '适合整理思绪、修养身心的时期。与其向外追逐，不如先做好手头细微之事。',
        aspects: {
          '愿望': '尚需时日，莫要强求',
          '待人': '改日相逢，各自安好',
          '失物': '在常去之处，可再找',
          '旅行': '避开拥挤，幽静为宜',
          '商卖': '宜细水长流，忌豪赌',
          '学业': '查漏补缺，巩固基础',
          '恋爱': '保持分寸，渐生好感',
          '健康': '早睡早起，精神自足'
        }
      }
    ],
    '末吉': [
      {
        poem: '寒梅初绽雪中枝，尚待春回暖日时。',
        meaning: '黎明前的微光已现，但尚未到全力绽放之时。此时最宜蓄锐待发，切勿急躁。',
        aspects: {
          '愿望': '延迟方吉，暂缓推进',
          '待人': '恐有阻隔，耐心候之',
          '失物': '恐难复得，权当破财消灾',
          '旅行': '若非必要，延后更佳',
          '商卖': '静观其变，慎防破耗',
          '学业': '切忌浮躁，多下苦功',
          '恋爱': '尚在磨合，多听少言',
          '健康': '慎防风寒，多饮温水'
        }
      },
      {
        poem: '暗夜行舟看北斗，风涛过后见沙洲。',
        meaning: '当下或许略有迷茫，但只要守住本心与原则，风波过后局势自会柳暗花明。',
        aspects: {
          '愿望': '初时艰难，后期转机',
          '待人': '恐爽约，宜另有安排',
          '失物': '难寻，换新亦好',
          '旅行': '注意交通，谨守时间',
          '商卖': '量入为出，规避风险',
          '学业': '切勿偏科，稳住心神',
          '恋爱': '冷静思考，莫因小事争执',
          '健康': '调适情绪，舒缓压力'
        }
      }
    ],
    '凶': [
      {
        poem: '乌云蔽月夜微凉，且敛锋芒避风霜。',
        meaning: '运势暂时处于低谷，凶签正是神明的温柔警示。今日宜静不宜动，退一步则海阔天空。',
        aspects: {
          '愿望': '暂难遂意，宜另谋良机',
          '待人': '难至，切莫空等',
          '失物': '难以寻回，切勿自责',
          '旅行': '宜取消或延期，居家安稳',
          '商卖': '切忌投资，严防损失',
          '学业': '专心致志，勿受外界干扰',
          '恋爱': '少言慎行，避开意气之争',
          '健康': '极需休养，留意旧疾'
        }
      },
      {
        poem: '落叶飘零秋水冷，收帆系缆待晴明。',
        meaning: '诸事多有阻力，切忌逆势强求。将此签系于神社清净处化去厄运，静待转机即可。',
        aspects: {
          '愿望': '时运未至，切勿强行',
          '待人': '音讯杳然，顺其自然',
          '失物': '已远去，难复得',
          '旅行': '多有波折，慎行慎行',
          '商卖': '停手观望，保本为上',
          '学业': '重新审视方法，勿盲目',
          '恋爱': '暂且冷静，勿冲动决定',
          '健康': '谨防跌撞，饮食清淡'
        }
      }
    ]
  };

  function toJapaneseNumber(num) {
    const digits = ['零', '一', '二', '三', '四', '五', '六', '七', '八', '九'];
    if (num <= 0) return '零';
    if (num < 10) return digits[num];
    if (num === 10) return '十';
    if (num < 20) return '十' + digits[num % 10];
    if (num < 100) {
      const tens = Math.floor(num / 10);
      const ones = num % 10;
      return digits[tens] + '十' + (ones ? digits[ones] : '');
    }
    if (num === 100) return '百';
    return String(num);
  }

  function pickTier(settings, pityCount) {
    const force = settings.forceTier;
    if (force && force !== 'auto' && TIER_META[force]) {
      return { tier: force, reason: 'debug-force' };
    }

    const pityLimit = Number(settings.pityThreshold) || 0;
    if (pityLimit > 0 && pityCount + 1 >= pityLimit) {
      return { tier: '大吉', reason: 'pity' };
    }

    const weights = settings.weights || {};
    let total = 0;
    for (const t of TIER_ORDER) {
      total += Math.max(0, Number(weights[t] ?? TIER_META[t].defaultWeight));
    }

    if (total <= 0) {
      return { tier: '吉', reason: 'fallback' };
    }

    let roll = Math.random() * total;
    for (const t of TIER_ORDER) {
      const w = Math.max(0, Number(weights[t] ?? TIER_META[t].defaultWeight));
      if (roll < w) {
        return { tier: t, reason: 'random' };
      }
      roll -= w;
    }

    return { tier: '吉', reason: 'random' };
  }

  function drawFortune(settings, pityCount) {
    const { tier, reason } = pickTier(settings, pityCount);
    const meta = TIER_META[tier];
    const pool = FORTUNE_POOL[tier] || FORTUNE_POOL['吉'];
    const picked = pool[Math.floor(Math.random() * pool.length)];

    const stickTotal = Math.max(16, Math.min(100, Number(settings.stickCount) || 64));
    const stickNumber = 1 + Math.floor(Math.random() * stickTotal);
    const stickLabel = '第' + toJapaneseNumber(stickNumber) + '番';

    const customPoem = (settings.customPoem || '').trim();
    const customMeaning = (settings.customMeaning || '').trim();

    return {
      id: Date.now().toString(36) + '-' + Math.random().toString(36).slice(2, 6),
      timestamp: Date.now(),
      tier,
      meta,
      reason,
      stickNumber,
      stickLabel,
      poem: customPoem || picked.poem,
      meaning: customMeaning || picked.meaning,
      aspects: Object.assign({}, picked.aspects)
    };
  }

  global.OmikujiFortunes = {
    TIER_META,
    TIER_ORDER,
    FORTUNE_POOL,
    toJapaneseNumber,
    drawFortune
  };
})(window);
