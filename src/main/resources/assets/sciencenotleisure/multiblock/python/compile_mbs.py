from __future__ import annotations

from pathlib import Path

from mbs_codec import write_mbs


PYTHON_DIR = Path(__file__).resolve().parent
RESOURCE_MULTIBLOCK_ROOT = PYTHON_DIR.parent


def parse_txt_text(text: str) -> list[list[str]]:
    """Parse text emitted by decompile_mbs.py."""
    rows: list[list[str]] = []
    for line in text.splitlines():
        if line:
            rows.append(line.split(","))
    return rows


def compile_file(path: Path) -> Path:
    structure = parse_txt_text(path.read_text(encoding="utf-8"))
    output_path = path.with_suffix(".mbs")
    write_mbs(output_path, structure)
    return output_path


def find_txt_files(root: Path) -> list[Path]:
    python_dir = (root / "python").resolve()
    txt_files: list[Path] = []
    for txt_file in sorted(root.rglob("*.txt")):
        resolved = txt_file.resolve()
        if resolved == python_dir or python_dir in resolved.parents:
            continue
        txt_files.append(txt_file)
    return txt_files


def main() -> None:
    print("该工具会把 decompile_mbs.py 反编译出的 .txt 文本重新编译为 .mbs 二进制文件。")
    target = input("请输入相对 multiblock 资源目录的 .txt 路径，或输入 * 处理全部：").strip()
    if not target:
        raise ValueError("必须输入要处理的目标路径")

    if target == "*":
        for txt_file in find_txt_files(RESOURCE_MULTIBLOCK_ROOT):
            output = compile_file(txt_file)
            print(f"已编译：{txt_file.relative_to(RESOURCE_MULTIBLOCK_ROOT)} -> {output.relative_to(RESOURCE_MULTIBLOCK_ROOT)}")
        return

    source = (RESOURCE_MULTIBLOCK_ROOT / target).resolve()
    output = compile_file(source)
    print(f"已编译：{source.name} -> {output.name}")


if __name__ == "__main__":
    main()
