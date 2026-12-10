#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""从用户导出的数据库生成内置种子电台（去重 + 介绍文本 + 节目单地址）。
版本：0.1.5
用法：python3 tools/gen_seed.py <input.db> <output.json.gz>
"""
import gzip
import json
import os
import re
import sqlite3
import sys
import unicodedata

VERSION = 1

LANG_ZH = {
    "chinese": "中文", "cantonese": "粤语", "hokkien": "闽南语", "hakka": "客家话",
    "teochew": "潮汕话", "uyghur": "维吾尔语", "tibetan": "藏语", "mongolian": "蒙古语",
    "kazakh": "哈萨克语", "english": "英语", "japanese": "日语", "korean": "韩语",
    "russian": "俄语", "ukrainian": "乌克兰语", "german": "德语", "french": "法语",
    "spanish": "西班牙语", "portuguese": "葡萄牙语", "italian": "意大利语",
    "arabic": "阿拉伯语", "hindi": "印地语", "bengali": "孟加拉语", "tamil": "泰米尔语",
    "telugu": "泰卢固语", "malayalam": "马拉雅拉姆语", "kannada": "卡纳达语",
    "gujarati": "古吉拉特语", "marathi": "马拉地语", "punjabi": "旁遮普语",
    "urdu": "乌尔都语", "nepali": "尼泊尔语", "sinhala": "僧伽罗语", "bhojpuri": "博杰普尔语",
    "odia": "奥里亚语", "sanskrit": "梵语", "turkish": "土耳其语", "dutch": "荷兰语",
    "polish": "波兰语", "czech": "捷克语", "slovak": "斯洛伐克语", "slovenian": "斯洛文尼亚语",
    "croatian": "克罗地亚语", "serbian": "塞尔维亚语", "bosnian": "波斯尼亚语",
    "macedonian": "马其顿语", "montenegrin": "黑山语", "bulgarian": "保加利亚语",
    "romanian": "罗马尼亚语", "hungarian": "匈牙利语", "greek": "希腊语", "hebrew": "希伯来语",
    "persian": "波斯语", "kurdish": "库尔德语", "dari": "达里语", "pashto": "普什图语",
    "azerbaijani": "阿塞拜疆语", "armenian": "亚美尼亚语", "georgian": "格鲁吉亚语",
    "uzbek": "乌兹别克语", "belarusian": "白俄罗斯语", "lithuanian": "立陶宛语",
    "latvian": "拉脱维亚语", "estonian": "爱沙尼亚语", "finnish": "芬兰语",
    "swedish": "瑞典语", "norwegian": "挪威语", "danish": "丹麦语", "icelandic": "冰岛语",
    "irish": "爱尔兰语", "welsh": "威尔士语", "scottish gaelic": "苏格兰盖尔语",
    "maltese": "马耳他语", "luxembourgish": "卢森堡语", "albanian": "阿尔巴尼亚语",
    "catalan": "加泰罗尼亚语", "basque": "巴斯克语", "galician": "加利西亚语",
    "esperanto": "世界语", "latin": "拉丁语", "indonesian": "印尼语", "malay": "马来语",
    "javanese": "爪哇语", "sundanese": "巽他语", "filipino": "菲律宾语", "thai": "泰语",
    "vietnamese": "越南语", "khmer": "高棉语", "lao": "老挝语", "burmese": "缅甸语",
    "swahili": "斯瓦希里语", "amharic": "阿姆哈拉语", "oromo": "奥罗莫语", "somali": "索马里语",
    "hausa": "豪萨语", "yoruba": "约鲁巴语", "igbo": "伊博语", "zulu": "祖鲁语",
    "xhosa": "科萨语", "afrikaans": "南非荷兰语", "chichewa": "齐切瓦语",
    "kinyarwanda": "卢旺达语", "kirundi": "基隆迪语", "luganda": "卢干达语",
    "shona": "绍纳语", "sesotho": "塞索托语", "setswana": "茨瓦纳语", "pijin": "皮金语",
    "creole": "克里奥尔语", "berber": "柏柏尔语", "guarani": "瓜拉尼语",
    "quechua": "克丘亚语", "aymara": "艾马拉语", "nahuatl": "纳瓦特尔语",
    "maori": "毛利语", "hawaiian": "夏威夷语", "aboriginal": "原住民语",
    "kashmiri": "克什米尔语", "kyrgyz": "吉尔吉斯语", "sindhi": "信德语",
    "turkmen": "土库曼语", "ladino": "拉迪诺语", "kreyol": "克里奥尔语",
    "bajau": "巴瑶语", "dusun": "杜顺语", "fulani": "富拉语", "kachin": "景颇语",
    "kadazan": "卡达山语", "lisu": "傈僳语", "murut": "毛律语", "rungus": "龙古斯语",
    "zaiwa": "载瓦语", "sepedi": "北索托语", "tshiven": "文达语",
}

GENRE_ZH = {
    "news": "新闻", "talk": "谈话", "traffic": "交通", "full service": "综合",
    "lifestyle": "生活", "economics": "财经", "agriculture": "农业",
    "literature": "文学", "storytelling": "评书故事", "anime": "动漫",
    "children": "少儿", "tv": "电视伴音", "music": "音乐", "pop": "流行音乐",
    "rock": "摇滚", "alternative": "另类摇滚", "dance": "舞曲", "electronic": "电子",
    "jazz": "爵士", "classical": "古典", "oldies": "怀旧金曲", "ambient": "氛围",
    "chillout": "轻音乐", "country": "乡村", "folk": "民谣", "hiphop": "嘻哈",
    "rnb": "节奏布鲁斯", "soul": "灵魂乐", "funk": "放克", "metal": "金属",
    "punk": "朋克", "indie": "独立", "reggae": "雷鬼", "reggaeton": "雷击顿",
    "latin": "拉丁", "sports": "体育", "comedy": "喜剧", "culture": "文化",
    "religious": "宗教", "holiday": "节日", "politics": "政治",
    "entertainment": "娱乐", "public": "公共广播", "world": "国际", "soundtrack": "原声",
    "disco": "迪斯科", "blues": "蓝调", "crosstalk": "相声", "internet radio": "网络电台",
    "bollywood": "宝莱坞", "60s": "60年代", "70s": "70年代", "80s": "80年代",
    "90s": "90年代", "00s": "00年代",
}

JUNK_NAMES = {
    "online radio", "unspecified name", "default stream", "instreamer",
    "my station name", "radiocaster stream", "stream", "a1radio",
    "unknown", "radio", "live", "test", "my radio",
}

PUNCT = re.compile(r"[\s\u3000\(\)（）\[\]【】《》<>·\-—_,，.。!！?？:：;；'\"“”‘’/\\|]+")


def clean(v):
    if v is None:
        return ""
    return str(v).strip()


def name_key(name):
    s = unicodedata.normalize("NFKC", name).lower()
    return PUNCT.sub("", s)


def lang_text(raw):
    out = []
    for part in clean(raw).split(","):
        part = part.strip().lower()
        if not part:
            continue
        zh = LANG_ZH.get(part)
        if zh is None:
            # 未收录语言保留原文，避免丢失信息
            zh = part
        if zh not in out:
            out.append(zh)
    return "、".join(out[:3])


def genre_text(raw):
    out = []
    for part in clean(raw).split(","):
        part = part.strip().lower()
        if not part or part in ("internet radio",):
            continue
        zh = GENRE_ZH.get(part)
        if zh is None:
            zh = part
        if zh not in out:
            out.append(zh)
    return "、".join(out[:3])


GENRE_KEYWORDS = [
    ("news", "新闻"), ("noticias", "新闻"), ("talk", "谈话"), ("traffic", "交通"),
    ("sport", "体育"), ("crosstalk", "相声"), ("story", "评书故事"),
    ("metal", "金属"), ("rock", "摇滚"), ("punk", "朋克"), ("jazz", "爵士"),
    ("classical", "古典"), ("opera", "古典"), ("electronic", "电子"),
    ("techno", "电子"), ("house", "电子"), ("trance", "电子"), ("edm", "电子"),
    ("dance", "舞曲"), ("disco", "迪斯科"), ("pop", "流行音乐"), ("hits", "流行音乐"),
    ("oldies", "怀旧金曲"), ("retro", "怀旧金曲"), ("country", "乡村"),
    ("folk", "民谣"), ("hiphop", "嘻哈"), ("hip hop", "嘻哈"), ("rap", "嘻哈"),
    ("rnb", "节奏布鲁斯"), ("soul", "灵魂乐"), ("funk", "放克"),
    ("reggae", "雷鬼"), ("latin", "拉丁"), ("salsa", "拉丁"),
    ("chill", "轻音乐"), ("lounge", "轻音乐"), ("ambient", "氛围"),
    ("blues", "蓝调"), ("indie", "独立"), ("alternative", "另类摇滚"),
    ("culture", "文化"), ("comedy", "喜剧"), ("religio", "宗教"),
    ("christian", "宗教"), ("islam", "宗教"), ("quran", "宗教"),
    ("anime", "动漫"), ("child", "少儿"), ("soundtrack", "原声"),
    ("world", "国际"), ("public", "公共广播"), ("family", "家庭"),
    ("lifestyle", "生活"), ("econom", "财经"), ("business", "财经"),
    ("agricult", "农业"), ("literature", "文学"), ("audiobook", "有声书"),
]

GENRE_BAD = re.compile(r"^#|^\d|kbps|^fm$|^am$|^radio$|^music$|^local|^misc$|^other$", re.I)


def guess_genre(raw):
    """从风格/标签中提取最多 3 个可读风格，过滤 #标签、码率、杂项。"""
    out = []
    for part in re.split(r"[,，;；/|、]", clean(raw)):
        part = part.strip().lower()
        if not part or GENRE_BAD.search(part):
            continue
        zh = GENRE_ZH.get(part)
        if zh is None:
            for kw, label in GENRE_KEYWORDS:
                if kw in part:
                    zh = label
                    break
        if zh and zh not in out:
            out.append(zh)
        if len(out) >= 3:
            break
    return "、".join(out)


def make_desc(name, country, language, category, tags, bitrate, codec):
    lang = lang_text(language)
    genre = guess_genre(category)
    if not genre:
        genre = guess_genre(tags)
    else:
        # 分类可能被污染（如重金属台被标成 60s），用标签补充更具体的风格
        extra = guess_genre(tags)
        if extra:
            merged = []
            for g in (genre + "、" + extra).split("、"):
                if g and g not in merged:
                    merged.append(g)
            genre = "、".join(merged[:3])
    pieces = []
    head = "《%s》" % name
    if country:
        head += "是来自%s的" % country
    else:
        head += "是一档"
    if genre:
        head += "%s类" % genre
    head += "网络电台"
    pieces.append(head)
    if lang:
        pieces.append("主要使用%s播出" % lang)
    if bitrate and int(bitrate) > 0:
        pieces.append("直播码率约%d kbps" % int(bitrate))
    elif codec and clean(codec).upper() not in ("", "UNKNOWN"):
        pieces.append("采用%s编码直播" % clean(codec).upper())
    text = "，".join(pieces) + "。"
    text += "可在本应用中直接收听；实际节目以电台播出为准。"
    return text


def main():
    if len(sys.argv) < 3:
        print("usage: gen_seed.py input.db output.json.gz")
        return 1
    db_path, out_path = sys.argv[1], sys.argv[2]
    conn = sqlite3.connect(db_path)
    conn.row_factory = sqlite3.Row
    rows = conn.execute(
        "SELECT name,stream_url,country,language,category,tags,source,is_favorite,"
        "last_played_at,bitrate,codec,stream_format,website,icon_url,description "
        "FROM stations WHERE stream_url LIKE 'http%'"
    ).fetchall()

    groups = {}
    dropped_junk = 0
    for r in rows:
        name = clean(r["name"])[:120]
        url = clean(r["stream_url"])
        if not name or not url:
            continue
        country = clean(r["country"])
        key = name_key(name)
        if key in JUNK_NAMES and not country and not clean(r["language"]) and not clean(r["category"]):
            dropped_junk += 1
            continue
        gkey = (key, country)
        score = (
            (8 if r["is_favorite"] else 0)
            + (4 if r["last_played_at"] else 0)
            + (4 if clean(r["description"]) else 0)
            + (2 if clean(r["website"]) else 0)
            + (1 if int(r["bitrate"] or 0) > 0 else 0)
        )
        if gkey not in groups or score > groups[gkey][0]:
            groups[gkey] = (score, r)

    stations = []
    for _, r in groups.values():
        name = clean(r["name"])[:120]
        website = clean(r["website"]) or None
        desc = clean(r["description"]) or make_desc(
            name, clean(r["country"]), clean(r["language"]), clean(r["category"]),
            clean(r["tags"]), r["bitrate"], r["codec"],
        )
        item = {
            "name": name,
            "streamUrl": clean(r["stream_url"]),
            "country": clean(r["country"]) or None,
            "language": clean(r["language"]) or None,
            "category": clean(r["category"]) or None,
            "tags": clean(r["tags"]) or None,
            "website": website,
            # 官网通常包含节目表/节目预告，作为可在线刷新的节目单入口
            "programUrl": website,
            "iconUrl": clean(r["icon_url"]) or None,
            "description": desc,
            "bitrate": int(r["bitrate"] or 0),
            "codec": clean(r["codec"]) or None,
            "streamFormat": clean(r["stream_format"]) or None,
        }
        stations.append(item)

    stations.sort(key=lambda s: (s["name"] or "").lower())
    payload = {
        "version": VERSION,
        "count": len(stations),
        "generatedAt": "2026-12-10",
        "stations": stations,
    }
    os.makedirs(os.path.dirname(os.path.abspath(out_path)), exist_ok=True)
    with gzip.open(out_path, "wt", encoding="utf-8", compresslevel=9) as f:
        json.dump(payload, f, ensure_ascii=False, separators=(",", ":"))

    size = os.path.getsize(out_path)
    print("input=%d kept=%d deduped=%d junk=%d size=%d" % (
        len(rows), len(stations), len(rows) - len(stations) - dropped_junk, dropped_junk, size))
    return 0


if __name__ == "__main__":
    sys.exit(main())
