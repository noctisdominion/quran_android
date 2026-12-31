"""Bundle independent, unmodified vector pages for the online Qalun reader."""
import hashlib
import pathlib
import sys
import zipfile
import pymupdf as pdf

path = pathlib.Path(sys.argv[1])
with path.open('rb') as f:
    assert hashlib.file_digest(f, 'sha256').hexdigest() == '8515ca0a612e3837170d8e5825abd2887fddd0021ad7ab5a93948f37d289567f'
doc = pdf.open(path)
assert len(doc) == 623
records = []
with zipfile.ZipFile("qalun-pages.zip", "w", compression=zipfile.ZIP_STORED) as z:
    for number in range(1, 605):
        index = number + 1
        with pdf.open() as page:
            # insert_pdf omits the page transparency group. Copy it with the resources
            # so the original blend color space and ICC profile survive the split.
            source = doc[index].xref
            group = doc.xref_get_key(source, "Group")[1]
            doc.xref_set_key(source, "Resources/PageGroup", group)
            page.insert_pdf(doc, from_page=index, to_page=index)
            target = page[0].xref
            copied = page.xref_get_key(target, "Resources/PageGroup")[1]
            page.xref_set_key(target, "Group", copied)
            page.xref_set_key(target, "Resources/PageGroup", "null")
            data = page.tobytes(garbage=3, deflate=True, no_new_id=True)
        if '--check' in sys.argv:
            with pdf.open(stream=data, filetype='pdf') as copy:
                opts = dict(matrix=pdf.Matrix(0.45, 0.45))
                assert len(copy) == 1 and doc[index].get_pixmap(**opts).digest == copy[0].get_pixmap(**opts).digest, number
        info = zipfile.ZipInfo(f"{number:03d}.pdf")
        z.writestr(info, data)
        start = info.header_offset + 30 + len(info.filename)
        records.append(f"{number} {start} {len(data)} {hashlib.sha256(data).hexdigest()}")
        if number % 100 == 0:
            print("processed", number, flush=True)
    z.writestr(zipfile.ZipInfo("index.txt"), "\n".join(records)+"\n")
pathlib.Path('qalun_stream.txt').write_text('\n'.join(records)+'\n')
with open("qalun-pages.zip","rb") as z:
    for row in records:
        page, start, length, digest = row.split()
        z.seek(int(start))
        assert hashlib.sha256(z.read(int(length))).hexdigest() == digest
    print('All 604 byte ranges verified.')
