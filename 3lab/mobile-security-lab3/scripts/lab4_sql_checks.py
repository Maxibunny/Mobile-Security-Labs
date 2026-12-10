#!/usr/bin/env python3
"""Проверяет SQL миграции и DAO. Использует условные BLOB, не проверяет AndroidKeyStore."""
from pathlib import Path
import re, sqlite3
p=Path(__file__).resolve().parents[1]/'notes/src/main/java/edu/androidsec/notes/data/db'
s=(p/'NotesDatabase.kt').read_text(encoding='utf-8'); dao=(p/'NoteDao.kt').read_text(encoding='utf-8')
block=s.split('val MIGRATION_2_3:',1)[1].split('fun create(',1)[0]
columns=re.findall(r'db\.execSQL\("(ALTER TABLE notes ADD COLUMN [^"]+)"\)',block)
assert len(columns)==6
select=re.search(r'db\.query\("(SELECT id, title, body, tags FROM notes[^"]+)"\)',block).group(1)
update=re.search(r'db\.execSQL\("""(UPDATE notes SET.*?)"""',block,re.S).group(1)
c=sqlite3.connect(':memory:')
c.execute("CREATE TABLE notes(id INTEGER PRIMARY KEY, title TEXT NOT NULL, body TEXT NOT NULL, photo_path TEXT, updated_at INTEGER NOT NULL, tags TEXT NOT NULL DEFAULT '', is_secret INTEGER NOT NULL DEFAULT 0, pending_delete_at INTEGER NOT NULL DEFAULT 0)")
c.executemany('INSERT INTO notes VALUES(?,?,?,?,?,?,?,?)',[(1,'Public','body',None,10,'tag',0,0),(2,'Secret','body','photo',20,'tag',1,0),(3,'Pending','body',None,30,'tag',1,99)])
c.commit()
original=c.execute('SELECT * FROM notes ORDER BY id').fetchall()
# Сначала имитируем откат транзакции, затем успешное изменение схемы и строк.
for rollback in (True,False):
 c.execute('BEGIN')
 for sql in columns: c.execute(sql)
 visited=[]
 while (row := c.execute(select).fetchone()) is not None:
  i=row[0]; assert i not in visited; visited.append(i)
  c.execute(update,(*[bytes([n])*12 for n in range(1,7)],i))
 assert set(visited)=={2,3}
 if rollback:
  c.rollback(); assert c.execute('SELECT * FROM notes ORDER BY id').fetchall()==original
  print('PASS migration rollback')
 else: c.commit()
rows=c.execute('SELECT * FROM notes ORDER BY id').fetchall()
assert rows[0][:8]==original[0] and rows[0][8:]==(None,)*6
for row,old in zip(rows[1:],original[1:]):
 assert row[:8]==(old[0],'','',old[3],old[4],'',old[6],old[7])
 assert all(x is not None for x in row[8:])
print('PASS migration SQL (ordinary, secret and pending; mock ciphertext)')
# Проверяем запросы поиска на тестовой базе: секретные строки не должны возвращаться.
queries = re.findall(r'@Query\("""((?:(?!""").)*)"""\)\s*fun (searchByTitle|searchNewest|searchOldest)', dao, re.S)
assert len(queries) == 3, queries
for sql, name in queries:
 assert 'is_secret = 0' in sql, name
 assert [x[0] for x in c.execute(sql,{'pattern':'%'})]==[1], name
print('PASS secret rows excluded from search')
sql=re.search(r'@Query\("""(UPDATE notes SET title=:title.*?)"""',dao,re.S).group(1)
# Проверяем атомарный переход обычной записи в секретную и обратно.
args=dict(id=1,title='',body='',photoPath=None,updatedAt=50,tags='',secret=1,**{f+k:b'blob' for f in ('title','body','tags') for k in ('Cipher','Iv')})
assert c.execute(sql,args).rowcount==1
assert c.execute('SELECT title, is_secret, title_cipher FROM notes WHERE id=1').fetchone()==('',1,b'blob')
args.update(title='Public',body='body',tags='tag',secret=0,**{f+k:None for f in ('title','body','tags') for k in ('Cipher','Iv')})
assert c.execute(sql,args).rowcount==1
assert c.execute('SELECT title, is_secret, title_cipher FROM notes WHERE id=1').fetchone()==('Public',0,None)
print('PASS both secrecy transitions in SQL')
