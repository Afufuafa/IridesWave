package com.irideswave.model

/**
 * OpenUtau-Compatible Voicebank & Phoneme Model (Pure Kotlin, core-model).
 *
 * Open-source attribution:
 *  - Voicebank directory layout, `character.txt`, `oto.ini`, and `dsconfig.yaml` conventions
 *    follow the open-source OpenUtau project (https://github.com/stakira/OpenUtau, MIT License)
 *    and the UTAU `oto.ini` specification.
 */
enum class VocalBackendKind {
    BUILTIN_FORMANT,
    OPENUTAU_UTAU,
    OPENUTAU_DIFFSINGER
}

data class OpenUtauVoicebank(
    val id: String,
    val name: String,
    val author: String = "IridesWave",
    val language: String = "ZH / JA / EN",
    val backend: VocalBackendKind = VocalBackendKind.BUILTIN_FORMANT,
    val rootDir: String = "",
    val otoCount: Int = 0,
    val builtInProfileIndex: Int = 0, // 0=Sora Female, 1=Ren Male, 2=Kana Bright
    val accentHex: Long = 0xFFD492B4L,
    val isBundled: Boolean = false
)

data class OpenUtauOtoEntry(
    val wavRelativePath: String,
    val alias: String,
    val offsetMs: Double = 0.0,
    val consonantMs: Double = 60.0,
    val cutoffMs: Double = -50.0, // Negative = ms from offset; Positive = ms from end of wav
    val preutteranceMs: Double = 40.0,
    val overlapMs: Double = 15.0
)

data class VocalPhonemeAnalysis(
    val normalizedAlias: String,
    val vowelId: Int,           // Primary / start vowel: 0=a, 1=e, 2=i, 3=o, 4=u, 5=n/hum, 6=yu/v, 7=er
    val vowelEndId: Int = vowelId, // Glide target vowel for diphthongs & nasal codas (e.g., ai->a..i, ang->a..n)
    val consonantKind: Int = 0, // 0=none, 1=sibilant, 2=aspirated, 3=nasal(m/n), 4=liquid(l/r/w/y), 5=unvoiced plosive(p/t/k), 6=voiced plosive(b/d/g)
    val consonantFreqHz: Float = 4200f
)

object OpenUtauBuiltinVoicebanks {
    val bundled: List<OpenUtauVoicebank> = listOf(
        OpenUtauVoicebank(
            id = "builtin_sora",
            name = "Sora · 晴空女声",
            author = "IridesWave (OpenUtau Compatible)",
            language = "ZH / JA / EN",
            backend = VocalBackendKind.BUILTIN_FORMANT,
            builtInProfileIndex = 0,
            accentHex = 0xFFD492B4L,
            isBundled = true
        ),
        OpenUtauVoicebank(
            id = "builtin_ren",
            name = "Ren · 沧海男声",
            author = "IridesWave (OpenUtau Compatible)",
            language = "ZH / JA / EN",
            backend = VocalBackendKind.BUILTIN_FORMANT,
            builtInProfileIndex = 1,
            accentHex = 0xFF7FA8C9L,
            isBundled = true
        ),
        OpenUtauVoicebank(
            id = "builtin_kana",
            name = "Kana · 星璃少女",
            author = "IridesWave (OpenUtau Compatible)",
            language = "ZH / JA / EN",
            backend = VocalBackendKind.BUILTIN_FORMANT,
            builtInProfileIndex = 2,
            accentHex = 0xFFE0A782L,
            isBundled = true
        )
    )
}

/**
 * Parses standard OpenUtau / UTAU `character.txt` and `oto.ini` text files.
 */
object OpenUtauOtoParser {
    fun parseCharacterTxt(text: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        text.lineSequence().forEach { raw ->
            val line = raw.trim().removePrefix("\uFEFF")
            val eq = line.indexOf('=')
            val sep = if (eq > 0) eq else line.indexOf(':')
            if (sep > 0) {
                val k = line.substring(0, sep).trim().lowercase()
                val v = line.substring(sep + 1).trim()
                if (k.isNotEmpty() && v.isNotEmpty()) out[k] = v
            }
        }
        return out
    }

    /**
     * Parses `oto.ini` lines of the form:
     *   `filename.wav=alias,offset,consonant,cutoff,preutterance,overlap`
     */
    fun parseOtoIni(text: String, subDirPrefix: String = ""): List<OpenUtauOtoEntry> {
        val out = mutableListOf<OpenUtauOtoEntry>()
        val prefix = subDirPrefix.trim('/', '\\').let { if (it.isEmpty()) "" else "$it/" }
        text.lineSequence().forEach { raw ->
            val line = raw.trim().removePrefix("\uFEFF")
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) return@forEach
            val eq = line.indexOf('=')
            if (eq <= 0) return@forEach
            val wavName = line.substring(0, eq).trim()
            if (wavName.isEmpty()) return@forEach
            val fields = line.substring(eq + 1).split(',')
            val rawAlias = fields.getOrNull(0)?.trim().orEmpty()
            val alias = rawAlias.ifEmpty { wavName.substringBeforeLast('.') }
            val offset = fields.getOrNull(1)?.trim()?.toDoubleOrNull() ?: 0.0
            val consonant = fields.getOrNull(2)?.trim()?.toDoubleOrNull() ?: 60.0
            val cutoff = fields.getOrNull(3)?.trim()?.toDoubleOrNull() ?: -50.0
            val preutt = fields.getOrNull(4)?.trim()?.toDoubleOrNull() ?: 40.0
            val overlap = fields.getOrNull(5)?.trim()?.toDoubleOrNull() ?: 15.0
            out.add(
                OpenUtauOtoEntry(
                    wavRelativePath = prefix + wavName,
                    alias = alias,
                    offsetMs = offset,
                    consonantMs = consonant,
                    cutoffMs = cutoff,
                    preutteranceMs = preutt,
                    overlapMs = overlap
                )
            )
        }
        return out
    }
}

/**
 * Compact Multilingual G2P Phonemizer (Chinese Hanzi/Pinyin + Japanese Kana/Romaji + English):
 *  - Converts lyric strings on MIDI notes into:
 *      1) normalized romaji/pinyin alias (for OpenUtau `oto.ini` CV/VCV lookup),
 *      2) vowel formant id (0=a, 1=e, 2=i, 3=o, 4=u, 5=n),
 *      3) consonant onset class (0=none, 1=sibilant, 2=aspirated, 3=nasal/liquid, 4=plosive).
 */
object OpenUtauPhonemizer {
    private val kanaToRomaji: Map<Char, String> = mapOf(
        'あ' to "a", 'い' to "i", 'う' to "u", 'え' to "e", 'お' to "o",
        'か' to "ka", 'き' to "ki", 'く' to "ku", 'け' to "ke", 'こ' to "ko",
        'さ' to "sa", 'し' to "shi", 'す' to "su", 'せ' to "se", 'そ' to "so",
        'た' to "ta", 'ち' to "chi", 'つ' to "tsu", 'て' to "te", 'と' to "to",
        'な' to "na", 'に' to "ni", 'ぬ' to "nu", 'ね' to "ne", 'の' to "no",
        'は' to "ha", 'ひ' to "hi", 'ふ' to "fu", 'へ' to "he", 'ほ' to "ho",
        'ま' to "ma", 'み' to "mi", 'む' to "mu", 'め' to "me", 'も' to "mo",
        'や' to "ya", 'ゆ' to "yu", 'よ' to "yo",
        'ら' to "ra", 'り' to "ri", 'る' to "ru", 'れ' to "re", 'ろ' to "ro",
        'わ' to "wa", 'を' to "wo", 'ん' to "n",
        'が' to "ga", 'ぎ' to "gi", 'ぐ' to "gu", 'げ' to "ge", 'ご' to "go",
        'ざ' to "za", 'じ' to "ji", 'ず' to "zu", 'ぜ' to "ze", 'ぞ' to "zo",
        'だ' to "da", 'ぢ' to "ji", 'づ' to "zu", 'で' to "de", 'ど' to "do",
        'ば' to "ba", 'び' to "bi", 'ぶ' to "bu", 'べ' to "be", 'ぼ' to "bo",
        'ぱ' to "pa", 'ぴ' to "pi", 'ぷ' to "pu", 'ぺ' to "pe", 'ぽ' to "po",
        // Katakana
        'ア' to "a", 'イ' to "i", 'ウ' to "u", 'エ' to "e", 'オ' to "o",
        'カ' to "ka", 'キ' to "ki", 'ク' to "ku", 'ケ' to "ke", 'コ' to "ko",
        'サ' to "sa", 'シ' to "shi", 'ス' to "su", 'セ' to "se", 'ソ' to "so",
        'タ' to "ta", 'チ' to "chi", 'ツ' to "tsu", 'テ' to "te", 'ト' to "to",
        'ナ' to "na", 'ニ' to "ni", 'ヌ' to "nu", 'ネ' to "ne", 'ノ' to "no",
        'ハ' to "ha", 'ヒ' to "hi", 'フ' to "fu", 'ヘ' to "he", 'ホ' to "ho",
        'マ' to "ma", 'ミ' to "mi", 'ム' to "mu", 'メ' to "me", 'モ' to "mo",
        'ヤ' to "ya", 'ユ' to "yu", 'ヨ' to "yo",
        'ラ' to "ra", 'リ' to "ri", 'ル' to "ru", 'レ' to "re", 'ロ' to "ro",
        'ワ' to "wa", 'ヲ' to "wo", 'ン' to "n"
    )

    // Common Chinese singing characters -> Pinyin syllable
    private val commonHanziPinyin: Map<Char, String> = mapOf(
        '啊' to "a", '爱' to "ai", '安' to "an", '吧' to "ba", '把' to "ba", '白' to "bai", '半' to "ban", '伴' to "ban", '抱' to "bao",
        '北' to "bei", '悲' to "bei", '奔' to "ben", '彼' to "bi", '变' to "bian", '别' to "bie",
        '冰' to "bing", '波' to "bo", '不' to "bu", '步' to "bu", '才' to "cai", '彩' to "cai",
        '藏' to "cang", '草' to "cao", '曾' to "ceng", '茶' to "cha", '长' to "chang", '唱' to "chang",
        '潮' to "chao", '尘' to "chen", '晨' to "chen", '城' to "cheng", '成' to "cheng", '初' to "chu",
        '触' to "chu", '穿' to "chuan", '窗' to "chuang", '吹' to "chui", '春' to "chun", '词' to "ci",
        '此' to "ci", '从' to "cong", '错' to "cuo", '大' to "da", '带' to "dai", '待' to "dai",
        '当' to "dang", '道' to "dao", '到' to "dao", '的' to "de", '灯' to "deng", '等' to "deng",
        '低' to "di", '地' to "di", '点' to "dian", '蝶' to "die", '定' to "ding", '冬' to "dong",
        '懂' to "dong", '动' to "dong", '都' to "dou", '独' to "du", '渡' to "du", '断' to "duan",
        '对' to "dui", '多' to "duo", '朵' to "duo", '而' to "er", '耳' to "er", '发' to "fa",
        '繁' to "fan", '放' to "fang", '飞' to "fei", '分' to "fen", '风' to "feng", '枫' to "feng",
        '逢' to "feng", '浮' to "fu", '改' to "gai", '感' to "gan", '港' to "gang", '高' to "gao",
        '告' to "gao", '歌' to "ge", '给' to "gei", '跟' to "gen", '更' to "geng", '孤' to "gu",
        '故' to "gu", '顾' to "gu", '光' to "guang", '归' to "gui", '过' to "guo", '海' to "hai",
        '还' to "hai", '寒' to "han", '好' to "hao", '和' to "he", '河' to "he", '黑' to "hei",
        '很' to "hen", '红' to "hong", '虹' to "hong", '后' to "hou", '呼' to "hu", '湖' to "hu",
        '花' to "hua", '华' to "hua", '画' to "hua", '话' to "hua", '怀' to "huai", '欢' to "huan",
        '唤' to "huan", '换' to "huan", '荒' to "huang", '黄' to "huang", '回' to "hui", '会' to "hui",
        '魂' to "hun", '火' to "huo", '或' to "huo", '记' to "ji", '季' to "ji", '寂' to "ji",
        '寄' to "ji", '家' to "jia", '间' to "jian", '见' to "jian", '渐' to "jian", '江' to "jiang",
        '将' to "jiang", '交' to "jiao", '街' to "jie", '结' to "jie", '界' to "jie", '今' to "jin",
        '尽' to "jin", '近' to "jin", '金' to "jin", '经' to "jing", '静' to "jing", '镜' to "jing",
        '晶' to "jing", '睛' to "jing", '惊' to "jing", '精' to "jing", '景' to "jing", '久' to "jiu",
        '九' to "jiu", '旧' to "jiu", '就' to "jiu", '聚' to "ju", '觉' to "jue", '开' to "kai", '看' to "kan",
        '靠' to "kao", '颗' to "ke", '可' to "ke", '刻' to "ke", '空' to "kong", '口' to "kou",
        '哭' to "ku", '苦' to "ku", '快' to "kuai", '狂' to "kuang", '啦' to "la", '来' to "lai",
        '蓝' to "lan", '浪' to "lang", '老' to "lao", '乐' to "le", '泪' to "lei", '冷' to "leng",
        '离' to "li", '里' to "li", '丽' to "li", '连' to "lian", '恋' to "lian", '脸' to "lian",
        '亮' to "liang", '凉' to "liang", '了' to "le", '林' to "lin", '铃' to "ling", '零' to "ling",
        '留' to "liu", '流' to "liu", '楼' to "lou", '路' to "lu", '露' to "lu", '旅' to "lv",
        '绿' to "lv", '落' to "luo", '吗' to "ma", '满' to "man", '慢' to "man", '漫' to "man",
        '茫' to "mang", '猫' to "mao", '没' to "mei", '每' to "mei", '美' to "mei", '门' to "men",
        '们' to "men", '梦' to "meng", '迷' to "mi", '密' to "mi", '眠' to "mian", '面' to "mian",
        '秒' to "miao", '明' to "ming", '名' to "ming", '命' to "ming", '默' to "mo", '陌' to "mo",
        '暮' to "mu", '目' to "mu", '那' to "na", '哪' to "na", '南' to "nan", '难' to "nan",
        '呢' to "ne", '能' to "neng", '你' to "ni", '年' to "nian", '念' to "nian", '鸟' to "niao",
        '宁' to "ning", '暖' to "nuan", '哦' to "o", '怕' to "pa", '旁' to "pang", '跑' to "pao",
        '陪' to "pei", '碰' to "peng", '飘' to "piao", '片' to "pian", '平' to "ping", '破' to "po",
        '期' to "qi", '起' to "qi", '气' to "qi", '千' to "qian", '牵' to "qian", '前' to "qian",
        '浅' to "qian", '桥' to "qiao", '悄' to "qiao", '亲' to "qin", '琴' to "qin", '青' to "qing",
        '轻' to "qing", '清' to "qing", '情' to "qing", '晴' to "qing", '请' to "qing", '秋' to "qiu",
        '去' to "qu", '曲' to "qu", '全' to "quan", '却' to "que", '然' to "ran", '让' to "rang",
        '热' to "re", '人' to "ren", '仍' to "reng", '日' to "ri", '融' to "rong", '柔' to "rou",
        '如' to "ru", '若' to "ruo", '散' to "san", '色' to "se", '山' to "shan", '闪' to "shan",
        '伤' to "shang", '上' to "shang", '烧' to "shao", '谁' to "shei", '深' to "shen", '身' to "shen",
        '神' to "shen", '声' to "sheng", '生' to "sheng", '盛' to "sheng", '失' to "shi", '诗' to "shi",
        '时' to "shi", '十' to "shi", '石' to "shi", '世' to "shi", '是' to "shi", '事' to "shi",
        '手' to "shou", '守' to "shou", '书' to "shu", '树' to "shu", '数' to "shu", '霜' to "shuang",
        '水' to "shui", '睡' to "shui", '瞬' to "shun", '说' to "shuo", '思' to "si", '丝' to "si",
        '似' to "si", '送' to "song", '诉' to "su", '宿' to "su", '碎' to "sui", '岁' to "sui",
        '所' to "suo", '她' to "ta", '他' to "ta", '它' to "ta", '踏' to "ta", '太' to "tai",
        '叹' to "tan", '糖' to "tang", '逃' to "tao", '天' to "tian", '甜' to "tian", '条' to "tiao",
        '跳' to "tiao", '听' to "ting", '停' to "ting", '痛' to "tong", '同' to "tong", '瞳' to "tong",
        '头' to "tou", '透' to "tou", '图' to "tu", '晚' to "wan", '万' to "wan", '弯' to "wan",
        '忘' to "wang", '望' to "wang", '往' to "wang", '微' to "wei", '为' to "wei", '未' to "wei",
        '温' to "wen", '吻' to "wen", '问' to "wen", '我' to "wo", '握' to "wo", '乌' to "wu",
        '无' to "wu", '舞' to "wu", '雾' to "wu", '夕' to "xi", '西' to "xi", '息' to "xi",
        '喜' to "xi", '细' to "xi", '下' to "xia", '夏' to "xia", '霞' to "xia", '仙' to "xian",
        '线' to "xian", '现' to "xian", '相' to "xiang", '香' to "xiang", '想' to "xiang", '向' to "xiang",
        '像' to "xiang", '消' to "xiao", '小' to "xiao", '笑' to "xiao", '些' to "xie", '写' to "xie",
        '谢' to "xie", '心' to "xin", '新' to "xin", '信' to "xin", '星' to "xing", '行' to "xing",
        '醒' to "xing", '幸' to "xing", '雪' to "xue", '寻' to "xun", '呀' to "ya", '烟' to "yan",
        '眼' to "yan", '颜' to "yan", '艳' to "yan", '阳' to "yang", '扬' to "yang", '样' to "yang",
        '遥' to "yao", '要' to "yao", '耀' to "yao", '也' to "ye", '夜' to "ye", '叶' to "ye",
        '一' to "yi", '衣' to "yi", '依' to "yi", '遗' to "yi", '已' to "yi", '忆' to "yi",
        '意' to "yi", '翼' to "yi", '音' to "yin", '银' to "yin", '印' to "yin", '樱' to "ying",
        '迎' to "ying", '影' to "ying", '映' to "ying", '永' to "yong", '拥' to "yong", '勇' to "yong",
        '优' to "you", '幽' to "you", '游' to "you", '有' to "you", '又' to "you", '右' to "you",
        '于' to "yu", '余' to "yu", '鱼' to "yu", '雨' to "yu", '语' to "yu", '羽' to "yu",
        '遇' to "yu", '远' to "yuan", '愿' to "yuan", '月' to "yue", '越' to "yue", '云' to "yun",
        '再' to "zai", '在' to "zai", '早' to "zao", '怎' to "zen", '绽' to "zhan", '站' to "zhan",
        '张' to "zhang", '照' to "zhao", '找' to "zhao", '着' to "zhe", '这' to "zhe", '真' to "zhen",
        '阵' to "zhen", '珍' to "zhen", '正' to "zheng", '之' to "zhi", '知' to "zhi", '只' to "zhi",
        '指' to "zhi", '纸' to "zhi", '中' to "zhong", '终' to "zhong", '钟' to "zhong", '重' to "zhong",
        '舟' to "zhou", '昼' to "zhou", '逐' to "zhu", '住' to "zhu", '转' to "zhuan", '追' to "zhui",
        '着' to "zhe", '紫' to "zi", '自' to "zi", '字' to "zi", '总' to "zong", '纵' to "zong",
        '走' to "zou", '最' to "zui", '醉' to "zui", '昨' to "zuo", '左' to "zuo", '做' to "zuo",
        // Extended everyday & nursery/pop singing vocabulary
        '二' to "er", '三' to "san", '四' to "si", '五' to "wu", '六' to "liu", '七' to "qi", '八' to "ba",
        '百' to "bai", '亿' to "yi", '个' to "ge", '挂' to "gua", '眨' to "zha", '眼' to "yan", '许' to "xu",
        '像' to "xiang", '中' to "zhong", '东' to "dong", '北' to "bei", '飞' to "fei", '跑' to "pao",
        '跳' to "tiao", '唱' to "chang", '玩' to "wan", '吃' to "chi", '喝' to "he", '买' to "mai", '卖' to "mai",
        '坐' to "zuo", '站' to "zhan", '写' to "xie", '读' to "du", '学' to "xue", '问' to "wen", '答' to "da",
        '说' to "shuo", '讲' to "jiang", '叫' to "jiao", '喊' to "han", '拍' to "pai", '拉' to "la", '推' to "tui",
        '爸' to "ba", '妈' to "ma", '哥' to "ge", '姐' to "jie", '弟' to "di", '妹' to "mei", '爷' to "ye", '奶' to "nai",
        '宝' to "bao", '贝' to "bei", '朋' to "peng", '友' to "you", '孩' to "hai", '子' to "zi", '女' to "nv", '男' to "nan",
        '狗' to "gou", '兔' to "tu", '熊' to "xiong", '龙' to "long", '马' to "ma", '羊' to "yang", '牛' to "niu",
        '木' to "mu", '土' to "tu", '雷' to "lei", '电' to "dian", '川' to "chuan", '河' to "he", '溪' to "xi",
        '粉' to "fen", '灰' to "hui", '绿' to "lv", '橙' to "cheng", '甜' to "tian", '酸' to "suan", '苦' to "ku",
        '喜' to "xi", '欢' to "huan", '乐' to "le", '幸' to "xing", '福' to "fu", '希' to "xi", '呀' to "ya",
        '啦' to "la", '嘛' to "ma", '哇' to "wa", '哟' to "yo", '哈' to "ha", '嘿' to "hei", '呜' to "wu", '嗯' to "n",
        // User-reported & frequent lyrical Hanzi (curated polyphone/override entries; full 20,992+ CJK handled by ICU resolver)
        '苟' to "gou", '且' to "qie", '铁' to "tie", '撕' to "si", '霓' to "ni", '虹' to "hong",
        '裂' to "lie", '碎' to "sui", '燃' to "ran", '焰' to "yan", '锈' to "xiu", '链' to "lian",
        '坠' to "zhui", '陨' to "yun", '穹' to "qiong", '渊' to "yuan", '烬' to "jin", '眸' to "mou"
    )

    /**
     * Optional platform full-CJK Hanzi -> Pinyin resolver (registered on Android API 29+ via
     * built-in ICU4J `Transliterator("Han-Latin")` covering all 20,992+ Unicode CJK characters!).
     */
    @Volatile
    var externalHanziPinyinResolver: ((Char) -> String?)? = null

    private val dynamicHanziCache = java.util.concurrent.ConcurrentHashMap<Char, String>()

    private fun resolveHanziPinyin(ch: Char): String? {
        commonHanziPinyin[ch]?.let { return it }
        dynamicHanziCache[ch]?.let { return it }
        val resolved = externalHanziPinyinResolver?.invoke(ch)?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        if (resolved != null) {
            dynamicHanziCache[ch] = resolved
        }
        return resolved
    }

    fun analyze(lyric: String): VocalPhonemeAnalysis {
        val raw = lyric.trim()
        if (raw.isEmpty() || raw == "-" || raw == "+") {
            return VocalPhonemeAnalysis(normalizedAlias = "a", vowelId = 0, consonantKind = 0)
        }
        val firstChar = raw.first()
        val syllable = when {
            firstChar in kanaToRomaji -> kanaToRomaji[firstChar]!!
            firstChar.code in 0x3400..0x9FFF || firstChar.code in 0xF900..0xFAFF -> {
                resolveHanziPinyin(firstChar) ?: run {
                    val vFallback = arrayOf("a", "e", "i", "o", "u")
                    vFallback[(firstChar.code and 0x7FFFFFFF) % vFallback.size]
                }
            }
            raw.all { it.code < 128 } -> raw.lowercase().replace(Regex("[^a-z]"), "").ifEmpty { "a" }
            else -> {
                val vFallback = arrayOf("a", "e", "i", "o", "u")
                vFallback[(firstChar.code and 0x7FFFFFFF) % vFallback.size]
            }
        }

        val consonantKind = when {
            syllable.startsWith("sh") || syllable.startsWith("ch") || syllable.startsWith("zh") ||
                syllable.startsWith("ts") || syllable.startsWith("s") || syllable.startsWith("x") ||
                syllable.startsWith("c") || syllable.startsWith("z") || syllable.startsWith("j") ||
                syllable.startsWith("q") -> 1 // sibilant
            syllable.startsWith("h") || syllable.startsWith("f") -> 2 // aspirated
            syllable.startsWith("m") || syllable.startsWith("n") -> 3 // nasal onset
            syllable.startsWith("l") || syllable.startsWith("r") ||
                syllable.startsWith("w") || syllable.startsWith("y") -> 4 // liquid / glide
            syllable.startsWith("p") || syllable.startsWith("t") || syllable.startsWith("k") -> 5 // unvoiced plosive
            syllable.startsWith("b") || syllable.startsWith("d") || syllable.startsWith("g") -> 6 // voiced plosive
            else -> 0
        }

        val consonantFreqHz = when {
            syllable.startsWith("sh") || syllable.startsWith("ch") || syllable.startsWith("zh") || syllable.startsWith("j") || syllable.startsWith("q") -> 3200f
            syllable.startsWith("s") || syllable.startsWith("x") || syllable.startsWith("c") || syllable.startsWith("z") || syllable.startsWith("ts") -> 6400f
            syllable.startsWith("f") -> 4800f
            syllable.startsWith("h") -> 2100f
            syllable.startsWith("t") || syllable.startsWith("d") -> 3800f
            syllable.startsWith("k") || syllable.startsWith("g") -> 1850f
            syllable.startsWith("p") || syllable.startsWith("b") -> 1050f
            else -> 2600f
        }

        // Strip leading initial consonant(s) to isolate the rime (vowel nucleus + diphthong/coda)
        val rime = syllable
            .removePrefix("zh").removePrefix("ch").removePrefix("sh").removePrefix("ts")
            .let { s ->
                if (s.length > 1 && s[0] in "bpmfdtnlgkhjqxzcsrwy") s.substring(1) else s
            }
            .ifEmpty { syllable }

        // Resolve start vowel & diphthong/coda target vowel for unmistakable lyric articulation!
        // Vowel IDs: 0=a, 1=e, 2=i, 3=o, 4=u, 5=n/ng(hum), 6=yu/v, 7=er
        val (vStart, vEnd) = when {
            syllable == "n" || syllable == "m" || syllable == "ng" || syllable == "hm" -> 5 to 5
            rime == "er" -> 7 to 7
            rime.startsWith("iang") || rime.startsWith("ian") -> 2 to 0
            rime.startsWith("iao") -> 2 to 3
            rime.startsWith("ia") -> 2 to 0
            rime.startsWith("ie") -> 2 to 1
            rime.startsWith("iu") || rime.startsWith("iou") -> 2 to 4
            rime.startsWith("ing") || rime.startsWith("in") -> 2 to 5
            rime.startsWith("uang") || rime.startsWith("uan") || rime.startsWith("ua") -> 4 to 0
            rime.startsWith("uai") -> 4 to 2
            rime.startsWith("uo") -> 4 to 3
            rime.startsWith("ui") || rime.startsWith("uei") -> 4 to 2
            rime.startsWith("un") || rime.startsWith("uen") -> 4 to 5
            rime.startsWith("ue") || rime.startsWith("ve") -> 6 to 1
            rime.startsWith("v") || syllable.startsWith("yu") || syllable.startsWith("ju") ||
                syllable.startsWith("qu") || syllable.startsWith("xu") -> 6 to 6
            rime.startsWith("ai") -> 0 to 2
            rime.startsWith("ao") -> 0 to 3
            rime.startsWith("ang") || rime.startsWith("an") -> 0 to 5
            rime.startsWith("ei") -> 1 to 2
            rime.startsWith("eng") || rime.startsWith("en") -> 1 to 5
            rime.startsWith("ou") -> 3 to 4
            rime.startsWith("ong") -> 3 to 5
            rime.contains("a") -> 0 to 0
            rime.contains("o") -> 3 to 3
            rime.contains("u") -> 4 to 4
            rime.contains("e") -> 1 to 1
            rime.contains("i") -> 2 to 2
            else -> 0 to 0
        }

        return VocalPhonemeAnalysis(
            normalizedAlias = syllable,
            vowelId = vStart,
            vowelEndId = vEnd,
            consonantKind = consonantKind,
            consonantFreqHz = consonantFreqHz
        )
    }
}
