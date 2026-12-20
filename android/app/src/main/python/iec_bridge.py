# -*- coding: utf-8 -*-
"""Android (Chaquopy) 与原解析引擎之间的桥接入口。

Java 侧调用示例：
    PyObject bridge = Python.getInstance().getModule("iec_bridge");
    String json = bridge.callAttr("parse_files", tablePath, paths, outDir).toString();

所有返回值均为 UTF-8 JSON 字符串，便于 Java 侧直接解析。
"""

from __future__ import annotations

import json
import os
import traceback


def _json(obj):
    return json.dumps(obj, ensure_ascii=False)


def probe_table(path):
    """检查点表是否可用，返回名称与点数。"""
    try:
        from app.pointtable import PointTable
        t = PointTable(path)
        return _json({
            "ok": not bool(t.error),
            "name": t.name,
            "count": t.count,
            "error": t.error or "",
        })
    except Exception as exc:
        return _json({"ok": False, "error": str(exc), "trace": traceback.format_exc()})


def parse_files(table_path, input_paths, out_dir):
    """解析报文并生成 HTML / TXT / CSV / 日志，返回统计 JSON。

    默认全量解析：含链路帧（心跳帧）、全部报文类别、不限制信息体数量。
    """
    try:
        from app import engine
        from app.pointtable import PointTable

        if not os.path.isfile(table_path):
            return _json({"ok": False, "error": "点表文件不存在: " + str(table_path)})
        paths = [p for p in input_paths if p and os.path.isfile(p)]
        if not paths:
            return _json({"ok": False, "error": "没有可解析的报文文件"})

        os.makedirs(out_dir, exist_ok=True)

        table = PointTable(table_path)
        options = engine.Options(
            proto="auto",
            table=table,
            show_raw=True,
            show_link=True,
            show_quality=True,
            show_link_frames=True,                   # 默认解析链路帧/心跳帧
            categories=set(engine.FILTER_KEYS),      # 全量报文类别
            max_frames=0,
            verbose_log=True,
        )

        results = []
        for p in paths:
            results.append(engine.parse_file(p, options))

        html_path = os.path.join(out_dir, "result.html")
        engine.write_html(results, html_path, options, max_objects=0)

        txt_path = os.path.join(out_dir, "result.txt")
        with open(txt_path, "w", encoding="utf-8-sig") as f:
            f.write(engine.render_all(results, options, max_objects=0))

        log_path = os.path.join(out_dir, "parse_log.txt")
        engine.write_log(results, log_path)

        csv_path = ""
        try:
            csv_path = os.path.join(out_dir, "result.csv")
            engine.write_csv(results, csv_path)
        except Exception:
            csv_path = ""

        return _json({
            "ok": True,
            "html": html_path,
            "txt": txt_path,
            "log": log_path,
            "csv": csv_path,
            "frames": sum(len(r.frames) for r in results),
            "objects": sum(sum(r.cat_objects.values()) for r in results),
            "errors": sum(len(r.errors) for r in results),
            "warnings": sum(len(r.warnings) for r in results),
            "table": table.name,
            "table_count": table.count,
            "table_error": table.error or "",
            "files": [os.path.basename(p) for p in paths],
        })
    except Exception as exc:
        return _json({"ok": False, "error": str(exc), "trace": traceback.format_exc()})
