package com.radio.xiaomiapp.core.util

/**
 * 标签归一化：把不同来源的国家/语言/风格写法归并到统一主词。
 * 词库依据实际拉取的 Radio Browser 目录（237 个国家写法、620 种语言写法、热门标签）。
 * 版本：0.1.5
 */
object TagNormalizer {

    private val SPLITTER = Regex("[,，;；/|、]")
    private val MULTI_SPLITTER = Regex("\\s+(?:and|&|\\+|y|e)\\s+", RegexOption.IGNORE_CASE)
    private val WHITESPACE = Regex("\\s+")
    private val FREQ = Regex("^\\d+(?:\\.\\d+)?\\s*(?:fm|am|mhz)?$", RegexOption.IGNORE_CASE)
    private val BITRATE = Regex("^\\d+(?:\\.\\d+)?\\s*(?:kbps|kbit|kb/s|kbit/s)$", RegexOption.IGNORE_CASE)
    private val CHANNEL = Regex("^(?:am|fm)\\d{2,4}$", RegexOption.IGNORE_CASE)
    private val DECADE = Regex("^(\\d{2})('?s|er)$|^(?:19|20)(\\d{2})s$", RegexOption.IGNORE_CASE)

    private val LANGUAGE_NOISE = setOf(
        "", "unknown", "other", "various", "various languages", "music",
        "1", "111", "123", "d", "e", "f", "+7 languages",
        "eight additional languages", "17 addtional languages",
        "multiple languages", "several languages", "no language",
        "pew", "pewhits", "pewhitsdesi"
    )

    private val GENRE_NOISE = setOf(
        "radio", "fm", "am", "online", "online only", "radio online",
        "local", "local radio", "regional", "middle-east", "africa",
        "america", "norteamérica", "latinoamérica", "américa",
        "ciudad de méxico", "mexico city", "cdmx", "valle de méxico",
        "estación", "moi merino", "waynesboro", "rest-asia",
        "various", "other", "unknown", "misc", "music radio",
        "chinese", "china", "internet radio",
        "far-east", "acir", "abc", "ac", "2 stations",
        // 省份/城市不是风格
        "北京", "上海", "天津", "重庆", "河北", "山西", "辽宁", "吉林", "黑龙江",
        "江苏", "浙江", "安徽", "福建", "江西", "山东", "河南", "湖北", "湖南",
        "广东", "广西", "海南", "四川", "贵州", "云南", "西藏", "陕西", "甘肃",
        "青海", "宁夏", "新疆", "内蒙古", "香港", "澳门", "台湾",
        // 台名/口号误入风格
        "中国之声", "1008可乐台", "5g智慧电台", "国家电台", "地方台"
    )

    private val COUNTRY_INVALID = setOf(
        "中文", "汉语", "普通话", "粤语", "英语", "日语", "韩语", "法语", "德语",
        "西班牙语", "俄语", "葡萄牙语", "阿拉伯语", "新闻", "音乐", "交通", "综合",
        "体育", "财经", "生活", "少儿", "电影", "宗教", "流行", "摇滚", "爵士"
    )

    /** 国家/地区：英文全称、缩写、中文别名 → 中文主词 */
    private val COUNTRY: Map<String, String> = HashMap<String, String>(320).apply {
        put("afghanistan", "阿富汗")
        put("albania", "阿尔巴尼亚")
        put("algeria", "阿尔及利亚")
        put("american samoa", "美属萨摩亚")
        put("andorra", "安道尔")
        put("angola", "安哥拉")
        put("anguilla", "安圭拉")
        put("antarctica", "南极洲")
        put("antigua and barbuda", "安提瓜和巴布达")
        put("argentina", "阿根廷")
        put("armenia", "亚美尼亚")
        put("aruba", "阿鲁巴")
        put("ascension and tristan da cunha saint helena", "阿森松与圣赫勒拿")
        put("australia", "澳大利亚")
        put("austria", "奥地利")
        put("azerbaijan", "阿塞拜疆")
        put("bahrain", "巴林")
        put("bangladesh", "孟加拉国")
        put("barbados", "巴巴多斯")
        put("belarus", "白俄罗斯")
        put("belgium", "比利时")
        put("belize", "伯利兹")
        put("benin", "贝宁")
        put("bermuda", "百慕大")
        put("bhutan", "不丹")
        put("bolivarian republic of venezuela", "委内瑞拉")
        put("bolivia", "玻利维亚")
        put("bonaire", "荷兰加勒比区")
        put("bosnia and herzegovina", "波黑")
        put("botswana", "博茨瓦纳")
        put("brazil", "巴西")
        put("british indian ocean territory", "英属印度洋领地")
        put("british virgin islands", "英属维尔京群岛")
        put("brunei darussalam", "文莱")
        put("bulgaria", "保加利亚")
        put("burkina faso", "布基纳法索")
        put("burundi", "布隆迪")
        put("cabo verde", "佛得角")
        put("cambodia", "柬埔寨")
        put("cameroon", "喀麦隆")
        put("canada", "加拿大")
        put("chad", "乍得")
        put("chile", "智利")
        put("china", "中国")
        put("christmas island", "圣诞岛")
        put("colombia", "哥伦比亚")
        put("costa rica", "哥斯达黎加")
        put("coted ivoire", "科特迪瓦")
        put("croatia", "克罗地亚")
        put("cuba", "古巴")
        put("curacao", "库拉索")
        put("cyprus", "塞浦路斯")
        put("czechia", "捷克")
        put("denmark", "丹麦")
        put("djibouti", "吉布提")
        put("dominica", "多米尼克")
        put("dutch part sint maarten", "荷属圣马丁")
        put("ecuador", "厄瓜多尔")
        put("egypt", "埃及")
        put("el salvador", "萨尔瓦多")
        put("eritrea", "厄立特里亚")
        put("estonia", "爱沙尼亚")
        put("eswatini", "斯威士兰")
        put("ethiopia", "埃塞俄比亚")
        put("fiji", "斐济")
        put("finland", "芬兰")
        put("france", "法国")
        put("french guiana", "法属圭亚那")
        put("french polynesia", "法属波利尼西亚")
        put("gabon", "加蓬")
        put("georgia", "格鲁吉亚")
        put("germany", "德国")
        put("ghana", "加纳")
        put("gibraltar", "直布罗陀")
        put("greece", "希腊")
        put("greenland", "格陵兰")
        put("grenada", "格林纳达")
        put("guadeloupe", "瓜德罗普")
        put("guam", "关岛")
        put("guatemala", "危地马拉")
        put("guernsey", "根西")
        put("guinea", "几内亚")
        put("guinea bissau", "几内亚比绍")
        put("guyana", "圭亚那")
        put("haiti", "海地")
        put("honduras", "洪都拉斯")
        put("hong kong", "中国香港")
        put("hungary", "匈牙利")
        put("iceland", "冰岛")
        put("india", "印度")
        put("indonesia", "印尼")
        put("iraq", "伊拉克")
        put("ireland", "爱尔兰")
        put("islamic republic of iran", "伊朗")
        put("isle of man", "马恩岛")
        put("israel", "以色列")
        put("italy", "意大利")
        put("jamaica", "牙买加")
        put("japan", "日本")
        put("jersey", "泽西")
        put("jordan", "约旦")
        put("kazakhstan", "哈萨克斯坦")
        put("kenya", "肯尼亚")
        put("kiribati", "基里巴斯")
        put("kosovo", "科索沃")
        put("kuwait", "科威特")
        put("kyrgyzstan", "吉尔吉斯斯坦")
        put("latvia", "拉脱维亚")
        put("lebanon", "黎巴嫩")
        put("lesotho", "莱索托")
        put("liberia", "利比里亚")
        put("libya", "利比亚")
        put("liechtenstein", "列支敦士登")
        put("lithuania", "立陶宛")
        put("luxembourg", "卢森堡")
        put("macao", "中国澳门")
        put("madagascar", "马达加斯加")
        put("malawi", "马拉维")
        put("malaysia", "马来西亚")
        put("maldives", "马尔代夫")
        put("mali", "马里")
        put("malta", "马耳他")
        put("martinique", "马提尼克")
        put("mauritania", "毛里塔尼亚")
        put("mauritius", "毛里求斯")
        put("mayotte", "马约特")
        put("mexico", "墨西哥")
        put("monaco", "摩纳哥")
        put("mongolia", "蒙古")
        put("montenegro", "黑山")
        put("montserrat", "蒙特塞拉特")
        put("morocco", "摩洛哥")
        put("mozambique", "莫桑比克")
        put("myanmar", "缅甸")
        put("namibia", "纳米比亚")
        put("nauru", "瑙鲁")
        put("nepal", "尼泊尔")
        put("new caledonia", "新喀里多尼亚")
        put("new zealand", "新西兰")
        put("nicaragua", "尼加拉瓜")
        put("nigeria", "尼日利亚")
        put("niue", "纽埃")
        put("norway", "挪威")
        put("oman", "阿曼")
        put("pakistan", "巴基斯坦")
        put("palau", "帕劳")
        put("panama", "巴拿马")
        put("papua new guinea", "巴布亚新几内亚")
        put("paraguay", "巴拉圭")
        put("peru", "秘鲁")
        put("poland", "波兰")
        put("portugal", "葡萄牙")
        put("puerto rico", "波多黎各")
        put("qatar", "卡塔尔")
        put("republic of north macedonia", "北马其顿")
        put("reunion", "留尼汪")
        put("romania", "罗马尼亚")
        put("rwanda", "卢旺达")
        put("saint kitts and nevis", "圣基茨和尼维斯")
        put("saint lucia", "圣卢西亚")
        put("saint pierre and miquelon", "圣皮埃尔和密克隆")
        put("saint vincent and the grenadines", "圣文森特和格林纳丁斯")
        put("samoa", "萨摩亚")
        put("san marino", "圣马力诺")
        put("saudi arabia", "沙特阿拉伯")
        put("senegal", "塞内加尔")
        put("serbia", "塞尔维亚")
        put("seychelles", "塞舌尔")
        put("sierra leone", "塞拉利昂")
        put("singapore", "新加坡")
        put("slovakia", "斯洛伐克")
        put("slovenia", "斯洛文尼亚")
        put("somalia", "索马里")
        put("south africa", "南非")
        put("south sudan", "南苏丹")
        put("spain", "西班牙")
        put("sri lanka", "斯里兰卡")
        put("state of palestine", "巴勒斯坦")
        put("suriname", "苏里南")
        put("sweden", "瑞典")
        put("switzerland", "瑞士")
        put("syrian arab republic", "叙利亚")
        put("taiwan, republic of china", "中国台湾")
        put("tajikistan", "塔吉克斯坦")
        put("thailand", "泰国")
        put("the bahamas", "巴哈马")
        put("the cayman islands", "开曼群岛")
        put("the central african republic", "中非")
        put("the cocos keeling islands", "科科斯（基林）群岛")
        put("the comoros", "科摩罗")
        put("the congo", "刚果（布）")
        put("the cook islands", "库克群岛")
        put("the democratic peoples republic of korea", "朝鲜")
        put("the democratic republic of the congo", "刚果（金）")
        put("the dominican republic", "多米尼加")
        put("the falkland islands malvinas", "福克兰群岛")
        put("the faroe islands", "法罗群岛")
        put("the french southern territories", "法属南部领地")
        put("the gambia", "冈比亚")
        put("the holy see", "梵蒂冈")
        put("the lao peoples democratic republic", "老挝")
        put("the marshall islands", "马绍尔群岛")
        put("the netherlands", "荷兰")
        put("the niger", "尼日尔")
        put("the philippines", "菲律宾")
        put("the republic of korea", "韩国")
        put("the republic of moldova", "摩尔多瓦")
        put("the russian federation", "俄罗斯")
        put("the seychelles", "塞舌尔")
        put("the south sudan", "南苏丹")
        put("the sudan", "苏丹")
        put("the turks and caicos islands", "特克斯和凯科斯群岛")
        put("the united arab emirates", "阿联酋")
        put("the united kingdom of great britain and northern ireland", "英国")
        put("the united states minor outlying islands", "美国本土外小岛屿")
        put("the united states of america", "美国")
        put("togo", "多哥")
        put("tonga", "汤加")
        put("trinidad and tobago", "特立尼达和多巴哥")
        put("tunisia", "突尼斯")
        put("turkmenistan", "土库曼斯坦")
        put("tuvalu", "图瓦卢")
        put("türkiye", "土耳其")
        put("us virgin islands", "美属维尔京群岛")
        put("uganda", "乌干达")
        put("ukraine", "乌克兰")
        put("united republic of tanzania", "坦桑尼亚")
        put("uruguay", "乌拉圭")
        put("uzbekistan", "乌兹别克斯坦")
        put("vanuatu", "瓦努阿图")
        put("vietnam", "越南")
        put("wallis and futuna", "瓦利斯和富图纳")
        put("yemen", "也门")
        put("zambia", "赞比亚")
        put("zimbabwe", "津巴布韦")
        // 常用别名与 ISO 双字母代码
        listOf("usa", "u.s.a", "u.s.a.", "u.s.", "us", "america", "united states",
            "the united states", "united states of america", "the united states of america")
            .forEach { put(it, "美国") }
        listOf("uk", "u.k.", "u.k", "gb", "britain", "great britain", "england",
            "scotland", "wales", "northern ireland")
            .forEach { put(it, "英国") }
        listOf("uae", "u.a.e.", "emirates").forEach { put(it, "阿联酋") }
        listOf("south korea", "korea", "republic of korea", "kr").forEach { put(it, "韩国") }
        listOf("north korea", "dprk", "kp").forEach { put(it, "朝鲜") }
        listOf("russia", "russian federation", "ru").forEach { put(it, "俄罗斯") }
        listOf("czech republic", "cz").forEach { put(it, "捷克") }
        listOf("turkey", "tr").forEach { put(it, "土耳其") }
        listOf("holland", "nl").forEach { put(it, "荷兰") }
        listOf("viet nam", "vn").forEach { put(it, "越南") }
        listOf("hongkong", "hong kong", "hk").forEach { put(it, "中国香港") }
        listOf("macau", "macao", "mo").forEach { put(it, "中国澳门") }
        listOf("taiwan", "tw").forEach { put(it, "中国台湾") }
        listOf("中国", "中华人民共和国", "cn", "china").forEach { put(it, "中国") }
        listOf("美国", "美利坚合众国").forEach { put(it, "美国") }
        listOf("英国", "大不列颠及北爱尔兰联合王国").forEach { put(it, "英国") }
        listOf("俄罗斯", "俄国").forEach { put(it, "俄罗斯") }
        listOf("韩国", "南韩", "大韩民国").forEach { put(it, "韩国") }
        listOf("朝鲜", "北韩").forEach { put(it, "朝鲜") }
        listOf("日本", "日本国", "jp").forEach { put(it, "日本") }
        listOf("德国", "德意志", "de").forEach { put(it, "德国") }
        listOf("法国", "法兰西", "fr").forEach { put(it, "法国") }
        listOf("西班牙", "es").forEach { put(it, "西班牙") }
        listOf("葡萄牙", "pt").forEach { put(it, "葡萄牙") }
        listOf("意大利", "it").forEach { put(it, "意大利") }
        listOf("荷兰").forEach { put(it, "荷兰") }
        listOf("比利时", "be").forEach { put(it, "比利时") }
        listOf("瑞士", "ch").forEach { put(it, "瑞士") }
        listOf("奥地利", "at").forEach { put(it, "奥地利") }
        listOf("瑞典", "se").forEach { put(it, "瑞典") }
        listOf("挪威", "no").forEach { put(it, "挪威") }
        listOf("丹麦", "dk").forEach { put(it, "丹麦") }
        listOf("芬兰", "fi").forEach { put(it, "芬兰") }
        listOf("波兰", "pl").forEach { put(it, "波兰") }
        listOf("捷克").forEach { put(it, "捷克") }
        listOf("希腊", "gr").forEach { put(it, "希腊") }
        listOf("土耳其").forEach { put(it, "土耳其") }
        listOf("印度", "in").forEach { put(it, "印度") }
        listOf("巴基斯坦", "pk").forEach { put(it, "巴基斯坦") }
        listOf("孟加拉国", "bd").forEach { put(it, "孟加拉国") }
        listOf("越南").forEach { put(it, "越南") }
        listOf("泰国", "th").forEach { put(it, "泰国") }
        listOf("马来西亚", "my").forEach { put(it, "马来西亚") }
        listOf("新加坡", "sg").forEach { put(it, "新加坡") }
        listOf("印度尼西亚", "印尼", "id").forEach { put(it, "印度尼西亚") }
        listOf("菲律宾", "ph").forEach { put(it, "菲律宾") }
        listOf("澳大利亚", "澳洲", "au").forEach { put(it, "澳大利亚") }
        listOf("新西兰", "nz").forEach { put(it, "新西兰") }
        listOf("加拿大", "ca").forEach { put(it, "加拿大") }
        listOf("墨西哥", "mx").forEach { put(it, "墨西哥") }
        listOf("巴西", "br").forEach { put(it, "巴西") }
        listOf("阿根廷", "ar").forEach { put(it, "阿根廷") }
        listOf("智利", "cl").forEach { put(it, "智利") }
        listOf("哥伦比亚", "co").forEach { put(it, "哥伦比亚") }
        listOf("秘鲁", "pe").forEach { put(it, "秘鲁") }
        listOf("南非", "za").forEach { put(it, "南非") }
        listOf("埃及", "eg").forEach { put(it, "埃及") }
        listOf("摩洛哥", "ma").forEach { put(it, "摩洛哥") }
        listOf("尼日利亚", "ng").forEach { put(it, "尼日利亚") }
        listOf("沙特阿拉伯", "sa").forEach { put(it, "沙特阿拉伯") }
        listOf("阿联酋").forEach { put(it, "阿联酋") }
        listOf("以色列", "il").forEach { put(it, "以色列") }
        listOf("伊朗").forEach { put(it, "伊朗") }
        listOf("伊拉克", "iq").forEach { put(it, "伊拉克") }
        listOf("乌克兰", "ua").forEach { put(it, "乌克兰") }
        listOf("罗马尼亚", "ro").forEach { put(it, "罗马尼亚") }
        listOf("匈牙利", "hu").forEach { put(it, "匈牙利") }
        listOf("爱尔兰", "ie").forEach { put(it, "爱尔兰") }
        listOf("冰岛", "is").forEach { put(it, "冰岛") }
        listOf("克罗地亚", "hr").forEach { put(it, "克罗地亚") }
        listOf("塞尔维亚", "rs").forEach { put(it, "塞尔维亚") }
        listOf("保加利亚", "bg").forEach { put(it, "保加利亚") }
        listOf("斯洛伐克", "sk").forEach { put(it, "斯洛伐克") }
        listOf("斯洛文尼亚", "si").forEach { put(it, "斯洛文尼亚") }
        listOf("立陶宛", "lt").forEach { put(it, "立陶宛") }
        listOf("拉脱维亚", "lv").forEach { put(it, "拉脱维亚") }
        listOf("爱沙尼亚", "ee").forEach { put(it, "爱沙尼亚") }
        listOf("中国香港", "香港").forEach { put(it, "中国香港") }
        listOf("中国澳门", "澳门").forEach { put(it, "中国澳门") }
        listOf("中国台湾", "台湾").forEach { put(it, "中国台湾") }
    }

    /** 语言别名 → 统一主词（英文小写，展示层再翻译） */
    private val LANGUAGE_EXACT: Map<String, String> = mapOf(
        "english" to "english", "en" to "english", "eng" to "english",
        "american english" to "english", "british english" to "english",
        "australian english" to "english", "canadian english" to "english",
        "caribbean english" to "english", "australia" to "english",
        "canada" to "english", "american" to "english", "ingles" to "english",
        "chinese" to "chinese", "mandarin" to "chinese", "中文" to "chinese",
        "普通话" to "chinese", "国语" to "chinese", "汉语" to "chinese",
        "zh" to "chinese", "chi" to "chinese", "china" to "chinese", "中国" to "chinese",
        "cantonese" to "cantonese", "cantonce" to "cantonese",
        "粤语" to "cantonese", "廣東話" to "cantonese", "yue" to "cantonese",
        "guangdong" to "cantonese", "hokkien" to "hokkien", "min nan" to "hokkien",
        "hakka" to "hakka", "客家话" to "hakka",
        "chaoshan dialect" to "teochew", "teochew" to "teochew", "潮汕话" to "teochew",
        "uyghur" to "uyghur", "维吾尔语" to "uyghur",
        "tibetan" to "tibetan", "藏语" to "tibetan",
        "mongolian" to "mongolian", "蒙古语" to "mongolian",
        "kazakh" to "kazakh", "哈萨克语" to "kazakh",
        "indian" to "hindi", "bollywood" to "hindi", "desi" to "hindi",
        "spanish" to "spanish", "español" to "spanish", "espanol" to "spanish",
        "castellano" to "spanish", "castilian" to "spanish", "espanish" to "spanish",
        "espaňol" to "spanish", "españa" to "spanish", "espana" to "spanish",
        "español internacional" to "spanish", "español - latinoamerica" to "spanish",
        "español argentina" to "spanish", "español mexico" to "spanish",
        "español chile" to "spanish", "español colombia" to "spanish",
        "español ecuador" to "spanish", "español españa" to "spanish",
        "español paraguay" to "spanish", "español peruano" to "spanish",
        "español uruguay" to "spanish", "colombia" to "spanish",
        "argentina" to "spanish", "chile" to "spanish", "peru" to "spanish",
        "uruguay" to "spanish", "paraguay" to "spanish", "ecuador" to "spanish",
        "german" to "german", "deutsch" to "german", "deutch" to "german",
        "de" to "german", "swiss german" to "german", "deutsch fränkisch" to "german",
        "german austrian" to "german", "gernan" to "german",
        "french" to "french", "français" to "french", "francais" to "french",
        "francaise" to "french", "francés" to "french", "frances" to "french",
        "franch" to "french", "fench" to "french", "frenc" to "french",
        "fra" to "french", "acadian french" to "french", "canadian french" to "french",
        "portuguese" to "portuguese", "português" to "portuguese",
        "portugues" to "portuguese", "brazilian portuguese" to "portuguese",
        "português brasil" to "portuguese", "brazilian" to "portuguese",
        "brasileiro" to "portuguese", "brasil" to "portuguese", "brazil" to "portuguese",
        "pt-br" to "portuguese", "pt" to "portuguese",
        "italian" to "italian", "italiano" to "italian", "it" to "italian",
        "japanese" to "japanese", "日本語" to "japanese", "jp" to "japanese",
        "japan" to "japanese", "japones" to "japanese",
        "korean" to "korean", "한국어" to "korean", "kr" to "korean", "korea" to "korean",
        "russian" to "russian", "русский" to "russian", "rus" to "russian", "ru" to "russian",
        "ру" to "russian", "язык: ру" to "russian",
        "arabic" to "arabic", "العربية" to "arabic", "عربي" to "arabic",
        "arabi" to "arabic", "ar" to "arabic", "moroccan arabic" to "arabic",
        "tunisian" to "arabic", "hindi" to "hindi", "हिन्दी" to "hindi",
        "bengali" to "bengali", "bangla" to "bengali",
        "tamil" to "tamil", "telugu" to "telugu", "malayalam" to "malayalam",
        "kannada" to "kannada", "gujarati" to "gujarati", "marathi" to "marathi",
        "punjabi" to "punjabi", "panjabi" to "punjabi", "urdu" to "urdu",
        "nepali" to "nepali", "sinhala" to "sinhala", "bhojpuri" to "bhojpuri",
        "odia" to "odia", "oriya" to "odia", "sanskrit" to "sanskrit",
        "turkish" to "turkish", "türkçe" to "turkish", "turkçe" to "turkish",
        "türkisch" to "turkish", "tr" to "turkish",
        "dutch" to "dutch", "nederlands" to "dutch", "flemish" to "dutch",
        "flammish" to "dutch", "vlaams" to "dutch",
        "polish" to "polish", "polski" to "polish", "polska" to "polish",
        "czech" to "czech", "čeština" to "czech", "bohemian" to "czech",
        "slovak" to "slovak", "slovenian" to "slovenian", "croatian" to "croatian",
        "croatia" to "croatian", "serbian" to "serbian", "bosnian" to "bosnian",
        "macedonian" to "macedonian", "montenegrin" to "montenegrin",
        "bulgarian" to "bulgarian", "bulgaria" to "bulgarian",
        "romanian" to "romanian", "romania" to "romanian", "română" to "romanian",
        "hungarian" to "hungarian", "greek" to "greek", "ελληνικά" to "greek",
        "hebrew" to "hebrew", "עברית" to "hebrew",
        "persian" to "persian", "farsi" to "persian", "parsi" to "persian",
        "kurdish" to "kurdish", "sorani" to "kurdish", "kurmanji" to "kurdish",
        "dari" to "dari", "pashto" to "pashto", "pushto" to "pashto",
        "azerbaijani" to "azerbaijani", "azeri" to "azerbaijani",
        "azer" to "azerbaijani", "azr" to "azerbaijani",
        "armenian" to "armenian", "georgian" to "georgian",
        "kazakh" to "kazakh", "uzbek" to "uzbek", "mongolian" to "mongolian",
        "ukrainian" to "ukrainian", "українська" to "ukrainian", "украина" to "ukrainian",
        "belarusian" to "belarusian", "lithuanian" to "lithuanian",
        "latvian" to "latvian", "estonian" to "estonian",
        "estonia" to "estonian", "finland" to "finnish", "finnish" to "finnish",
        "swedish" to "swedish", "norwegian" to "norwegian", "danish" to "danish",
        "icelandic" to "icelandic", "irish" to "irish", "welsh" to "welsh",
        "scottish gaelic" to "scottish gaelic", "maltese" to "maltese",
        "luxembourgish" to "luxembourgish", "albanian" to "albanian",
        "catalan" to "catalan", "catalá" to "catalan", "català" to "catalan",
        "basque" to "basque", "euskera" to "basque", "galician" to "galician",
        "esperanto" to "esperanto", "latin" to "latin",
        "indonesian" to "indonesian", "bahasa indonesia" to "indonesian", "id" to "indonesian",
        "malay" to "malay", "bahasa melayu" to "malay",
        "javanese" to "javanese", "sundanese" to "sundanese",
        "filipino" to "filipino", "tagalog" to "filipino",
        "thai" to "thai", "ไทย" to "thai", "vietnamese" to "vietnamese",
        "tiếng việt" to "vietnamese", "viet" to "vietnamese",
        "khmer" to "khmer", "lao" to "lao", "burmese" to "burmese",
        "swahili" to "swahili", "kiswahili" to "swahili",
        "amharic" to "amharic", "oromo" to "oromo", "somali" to "somali",
        "hausa" to "hausa", "yoruba" to "yoruba", "igbo" to "igbo",
        "zulu" to "zulu", "isizulu" to "zulu", "xhosa" to "xhosa",
        "afrikaans" to "afrikaans", "chichewa" to "chichewa",
        "kinyarwanda" to "kinyarwanda", "kirundi" to "kirundi",
        "luganda" to "luganda", "shona" to "shona", "sesotho" to "sesotho",
        "setswana" to "setswana", "pijin" to "pijin", "pigin" to "pijin",
        "creole" to "creole", "berber" to "berber", "berbere" to "berber",
        "guarani" to "guarani", "quechua" to "quechua", "aymara" to "aymara",
        "nahuatl" to "nahuatl", "maori" to "maori", "hawaiian" to "hawaiian",
        "aboriginal" to "aboriginal", "aboriginal languages" to "aboriginal",
        "bajau" to "bajau", "dusun" to "dusun", "fulani" to "fulani",
        "kachin" to "kachin", "kadazan" to "kadazan", "kreyol" to "creole",
        "kyrgyz" to "kyrgyz", "ladino" to "ladino", "lisu" to "lisu",
        "murut" to "murut", "rungus" to "rungus", "sindhi" to "sindhi",
        "standard moroccan amazigh" to "berber", "tshivenḓa" to "venda",
        "turkmen" to "turkmen", "zaiwa" to "zaiwa", "sepedi" to "northern sotho",
        "türkish" to "turkish"
    )

    private val LANGUAGE_PREFIXES: List<Pair<String, String>> = listOf(
        "american english" to "english", "british english" to "english",
        "australian english" to "english", "canadian english" to "english",
        "caribbean english" to "english", "swiss german" to "german",
        "deutsch fränkisch" to "german", "acadian french" to "french",
        "canadian french" to "french", "brazilian portuguese" to "portuguese",
        "mandarin chinese" to "chinese", "castellano" to "spanish",
        "español" to "spanish", "espanol" to "spanish", "espanish" to "spanish",
        "spanish" to "spanish", "english" to "english", "chinese" to "chinese",
        "german" to "german", "deutsch" to "german", "french" to "french",
        "français" to "french", "francais" to "french", "português" to "portuguese",
        "portugues" to "portuguese", "portuguese" to "portuguese",
        "italian" to "italian", "japanese" to "japanese", "korean" to "korean",
        "russian" to "russian", "arabic" to "arabic", "hindi" to "hindi",
        "bengali" to "bengali", "bangla" to "bengali", "turkish" to "turkish",
        "türkçe" to "turkish", "türkisch" to "turkish", "dutch" to "dutch",
        "polish" to "polish", "czech" to "czech", "greek" to "greek",
        "swedish" to "swedish", "norwegian" to "norwegian", "danish" to "danish",
        "finnish" to "finnish", "icelandic" to "icelandic", "ukrainian" to "ukrainian",
        "romanian" to "romanian", "hungarian" to "hungarian", "serbian" to "serbian",
        "croatian" to "croatian", "bosnian" to "bosnian", "bulgarian" to "bulgarian",
        "slovak" to "slovak", "slovenian" to "slovenian", "lithuanian" to "lithuanian",
        "latvian" to "latvian", "estonian" to "estonian", "albanian" to "albanian",
        "catalan" to "catalan", "basque" to "basque", "galician" to "galician",
        "indonesian" to "indonesian", "malay" to "malay", "thai" to "thai",
        "vietnamese" to "vietnamese", "burmese" to "burmese", "khmer" to "khmer",
        "nepali" to "nepali", "sinhala" to "sinhala", "tamil" to "tamil",
        "telugu" to "telugu", "malayalam" to "malayalam", "kannada" to "kannada",
        "gujarati" to "gujarati", "marathi" to "marathi", "punjabi" to "punjabi",
        "urdu" to "urdu", "persian" to "persian", "farsi" to "persian",
        "hebrew" to "hebrew", "kurdish" to "kurdish", "azerbaijani" to "azerbaijani",
        "kazakh" to "kazakh", "uzbek" to "uzbek", "mongolian" to "mongolian",
        "georgian" to "georgian", "armenian" to "armenian", "belarusian" to "belarusian",
        "macedonian" to "macedonian", "montenegrin" to "montenegrin",
        "swahili" to "swahili", "amharic" to "amharic", "somali" to "somali",
        "afrikaans" to "afrikaans", "filipino" to "filipino", "tagalog" to "filipino",
        "javanese" to "javanese", "sundanese" to "sundanese"
    )

    private val LANGUAGE_CONTAINS: List<Pair<String, String>> = listOf(
        "русск" to "russian", "العربية" to "arabic", "中文" to "chinese",
        "粤" to "cantonese", "日本語" to "japanese", "한국" to "korean",
        "español" to "spanish", "deutsch" to "german", "français" to "french",
        "português" to "portuguese", "italiano" to "italian", "arabic" to "arabic",
        "english" to "english", "spanish" to "spanish", "french" to "french",
        "german" to "german", "chinese" to "chinese", "russian" to "russian"
    )

    /** 风格别名 → 统一主词（英文小写，展示层再翻译） */
    private val GENRE_EXACT: Map<String, String> = mapOf(
        "news" to "news", "noticias" to "news", "information" to "news",
        "info" to "news", "新闻" to "news", "local news" to "news",
        "news talk" to "news",
        "talk" to "talk", "talk radio" to "talk", "谈话" to "talk",
        "traffic" to "traffic", "交通" to "traffic",
        "traffic radio broadcast" to "traffic", "traffic information" to "traffic",
        "full service" to "full service", "综合" to "full service",
        "lifestyle" to "lifestyle", "economics" to "economics",
        "agriculture" to "agriculture", "literature" to "literature",
        "storytelling" to "storytelling", "anime" to "anime",
        "children" to "children", "tv" to "tv",
        "crosstalk" to "crosstalk", "相声" to "crosstalk",
        "adult contemporary" to "adult contemporary",
        "audiobook" to "audiobook", "audiobooks" to "audiobook", "有声书" to "audiobook",
        "music" to "music", "música" to "music", "musica" to "music", "音乐" to "music",
        "pop" to "pop", "pop music" to "pop", "música pop" to "pop",
        "musica pop" to "pop", "top 40" to "pop", "top40" to "pop",
        "top hits" to "pop", "hits" to "pop", "charts" to "pop",
        "top charts" to "pop", "chart" to "pop", "流行" to "pop",
        "流行音乐" to "pop", "电影" to "soundtrack", "天主" to "religious",
        "rock" to "rock", "rock music" to "rock", "pop rock" to "rock",
        "classic rock" to "rock", "hard rock" to "rock", "摇滚" to "rock",
        "alternative rock" to "alternative",
        "dance" to "dance", "dance music" to "dance", "pop dance" to "dance",
        "eurodance" to "dance", "club" to "dance", "舞曲" to "dance",
        "electronic" to "electronic", "electronica" to "electronic",
        "electro" to "electronic", "edm" to "electronic", "techno" to "electronic",
        "house" to "electronic", "deep house" to "electronic", "trance" to "electronic",
        "dubstep" to "electronic", "drum and bass" to "electronic", "dnb" to "electronic",
        "电子" to "electronic",
        "jazz" to "jazz", "smooth jazz" to "jazz", "爵士" to "jazz",
        "classical" to "classical", "opera" to "classical", "古典" to "classical",
        "oldies" to "oldies", "retro" to "oldies", "evergreens" to "oldies",
        "old school" to "oldies", "oldschool" to "oldies",
        "classic hits" to "oldies", "怀旧" to "oldies",
        "ambient" to "ambient", "氛围" to "ambient",
        "chillout" to "chillout", "chill" to "chillout", "relax" to "chillout",
        "lounge" to "chillout", "easy listening" to "chillout", "放松" to "chillout",
        "country" to "country", "country music" to "country", "乡村" to "country",
        "folk" to "folk", "民谣" to "folk",
        "hip hop" to "hiphop", "hiphop" to "hiphop", "hip-hop" to "hiphop",
        "rap" to "hiphop", "urban" to "hiphop", "嘻哈" to "hiphop",
        "rnb" to "rnb", "r&b" to "rnb", "r'n'b" to "rnb", "节奏布鲁斯" to "rnb",
        "soul" to "soul", "灵魂" to "soul", "funk" to "funk", "放克" to "funk",
        "metal" to "metal", "heavy metal" to "metal", "金属" to "metal",
        "punk" to "punk", "punk rock" to "punk", "朋克" to "punk",
        "alternative" to "alternative", "indie" to "indie", "indie rock" to "indie",
        "另类" to "alternative", "独立" to "indie",
        "reggae" to "reggae", "雷鬼" to "reggae", "reggaeton" to "reggaeton",
        "latin" to "latin", "latino" to "latin", "latina" to "latin",
        "salsa" to "latin", "bachata" to "latin", "merengue" to "latin", "拉丁" to "latin",
        "sports" to "sports", "sport" to "sports", "体育" to "sports",
        "comedy" to "comedy", "喜剧" to "comedy",
        "culture" to "culture", "文化" to "culture",
        "religious" to "religious", "christian" to "religious", "islam" to "religious",
        "islamic" to "religious", "quran" to "religious", "gospel" to "religious",
        "宗教" to "religious",
        "holiday" to "holiday", "christmas" to "holiday",
        "christmas music" to "holiday", "圣诞" to "holiday",
        "politics" to "politics", "政治" to "politics",
        "entertainment" to "entertainment", "entretenimiento" to "entertainment",
        "variety" to "entertainment", "娱乐" to "entertainment",
        "public radio" to "public", "public" to "public", "公共" to "public",
        "world" to "world", "international" to "world", "world music" to "world",
        "世界" to "world", "soundtrack" to "soundtrack", "原声" to "soundtrack",
        "disco" to "disco", "迪斯科" to "disco", "blues" to "blues", "蓝调" to "blues",
        "60s" to "60s", "60's" to "60s", "1960s" to "60s", "60年代" to "60s",
        "70s" to "70s", "70's" to "70s", "1970s" to "70s", "70年代" to "70s",
        "80s" to "80s", "80's" to "80s", "1980s" to "80s", "80er" to "80s",
        "80年代" to "80s",
        "90s" to "90s", "90's" to "90s", "1990s" to "90s", "90年代" to "90s",
        "00s" to "00s", "00's" to "00s", "2000s" to "00s", "00年代" to "00s",
        "bollywood" to "bollywood", "宝莱坞" to "bollywood"
    )

    private val GENRE_KEYWORDS: List<Pair<String, String>> = listOf(
        "noticias" to "news", "news" to "news",
        "talk" to "talk",
        "hiphop" to "hiphop", "rap" to "hiphop",
        "rock" to "rock", "jazz" to "jazz", "classical" to "classical",
        "electronic" to "electronic", "electro" to "electronic", "edm" to "electronic",
        "techno" to "electronic", "house" to "electronic", "trance" to "electronic",
        "dance" to "dance", "club" to "dance",
        "pop" to "pop", "country" to "country", "folk" to "folk",
        "metal" to "metal", "punk" to "punk", "reggae" to "reggae",
        "latin" to "latin", "salsa" to "latin", "sport" to "sports",
        "chill" to "chillout", "lounge" to "chillout", "relax" to "chillout",
        "oldies" to "oldies", "retro" to "oldies", "christmas" to "holiday",
        "quran" to "religious", "islam" to "religious", "gospel" to "religious",
        "culture" to "culture", "comedy" to "comedy", "public" to "public",
        "soundtrack" to "soundtrack", "world" to "world", "disco" to "disco",
        "blues" to "blues", "soul" to "soul", "funk" to "funk",
        "indie" to "indie", "alternative" to "alternative", "ambient" to "ambient"
    )

    fun splitTokens(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(SPLITTER)
            .map { clean(it) }
            .filter { it.isNotBlank() && !it.equals("unknown", true) && !it.equals("未知", true) }
            .distinctBy { it.lowercase() }
    }

    /** 国家/地区归一化，未知值保留原文 */
    fun country(raw: String?): String? {
        val cleaned = clean(raw ?: return null)
        if (cleaned.isBlank()) return null
        // 先按国家词库匹配（china 也可作为国家）
        COUNTRY[cleaned]?.let { return it }
        val noThe = cleaned.removePrefix("the ").trim()
        COUNTRY[noThe]?.let { return it }
        val base = cleaned.substringBefore('(').trim()
        COUNTRY[base]?.let { return it }
        COUNTRY[base.removePrefix("the ").trim()]?.let { return it }
        // 语言/风格/省份误入国家字段时丢弃，避免下拉出现“中文”
        if (cleaned in COUNTRY_INVALID) return null
        if (LANGUAGE_EXACT.containsKey(cleaned) || GENRE_EXACT.containsKey(cleaned)) return null
        return raw.trim()
    }

    /** 语言归一化（支持多语言拆分与别名） */
    fun languageTokens(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val result = mutableListOf<String>()
        splitTokens(raw).forEach { part ->
            part.split(MULTI_SPLITTER).forEach { piece ->
                canonicalLanguage(piece)?.let { if (it !in result) result += it }
            }
        }
        return result
    }

    fun canonicalLanguageValue(value: String?): String? {
        if (value.isNullOrBlank()) return null
        return canonicalLanguage(value) ?: clean(value)
    }

    /** 风格归一化：category 允许未知值，tags 仅保留已知风格，避免地点/台名污染 */
    fun genreTokens(category: String?, tags: String?): List<String> {
        val fromCategory = splitTokens(category).mapNotNull { canonicalGenre(it, allowUnknown = true) }
        val fromTags = splitTokens(tags).mapNotNull { canonicalGenre(it, allowUnknown = false) }
        var tokens = (fromCategory + fromTags).distinct()
        val specific = tokens.filter { it != "music" }
        if (specific.isNotEmpty()) tokens = specific
        return tokens.take(12)
    }

    fun canonicalGenreValue(value: String?): String? {
        if (value.isNullOrBlank()) return null
        return canonicalGenre(value, allowUnknown = true) ?: clean(value)
    }

    private fun canonicalLanguage(raw: String): String? {
        val token = clean(raw)
        if (token.isBlank()) return null
        if (token in LANGUAGE_NOISE || token.contains("language")) return null
        if (FREQ.matches(token)) return null
        LANGUAGE_EXACT[token]?.let { return it }
        val base = token.substringBefore('(').trim()
        LANGUAGE_EXACT[base]?.let { return it }
        LANGUAGE_CONTAINS.firstOrNull { token.contains(it.first) }?.let { return it.second }
        LANGUAGE_PREFIXES.firstOrNull { token.startsWith(it.first) }?.let { return it.second }
        return token
    }

    private fun canonicalGenre(raw: String, allowUnknown: Boolean): String? {
        val token = clean(raw)
        if (token.isBlank()) return null
        if (token in GENRE_NOISE || token.contains("http") || token.contains("www.")) return null
        if (FREQ.matches(token) || BITRATE.matches(token) || CHANNEL.matches(token) || token.length <= 1) return null
        GENRE_EXACT[token]?.let { return it }
        val base = token.substringBefore('(').trim()
        GENRE_EXACT[base]?.let { return it }
        DECADE.find(token)?.let { match ->
            val value = match.groupValues[1].ifBlank { match.groupValues[3] }
            if (value.isNotBlank()) {
                val two = if (value.length == 4) value.takeLast(2) else value
                return "${two}s"
            }
        }
        val words = token.split(Regex("[\\s\\-_/]+"))
        GENRE_KEYWORDS.firstOrNull { (key, _) ->
            words.contains(key) || (key.contains(' ') && token.contains(key))
        }?.let { return it.second }
        return if (allowUnknown) token.take(24) else null
    }

    private fun clean(raw: String): String =
        raw.trim().lowercase()
            .replace(WHITESPACE, " ")
            .trim { it.isWhitespace() || it in ".,;:#'\"!?·_" }
}
