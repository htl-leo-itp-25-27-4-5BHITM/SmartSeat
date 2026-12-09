WITH relations AS (
    SELECT c.*
    FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
    WHERE n.nspname = 'public'
), inventory AS (
    SELECT concat_ws('|', 'relation', relname, relkind, relpersistence, relrowsecurity, relforcerowsecurity) AS item
    FROM relations
    UNION ALL
    SELECT concat_ws('|', 'column', r.relname, a.attnum, a.attname, format_type(a.atttypid, a.atttypmod),
                     a.attnotnull, a.attidentity, a.attgenerated, coalesce(pg_get_expr(d.adbin, d.adrelid), ''),
                     CASE WHEN a.attcollation = t.typcollation THEN '' ELSE a.attcollation::regcollation::text END)
    FROM relations r
    JOIN pg_attribute a ON a.attrelid = r.oid AND a.attnum > 0 AND NOT a.attisdropped
    JOIN pg_type t ON t.oid = a.atttypid
    LEFT JOIN pg_attrdef d ON d.adrelid = r.oid AND d.adnum = a.attnum
    WHERE r.relkind IN ('r', 'p')
    UNION ALL
    SELECT concat_ws('|', 'constraint', r.relname, c.conname, pg_get_constraintdef(c.oid), c.convalidated)
    FROM relations r JOIN pg_constraint c ON c.conrelid = r.oid
    UNION ALL
    SELECT concat_ws('|', 'index', r.relname, pg_get_indexdef(i.indexrelid), i.indisvalid, i.indisready)
    FROM relations r JOIN pg_index i ON i.indrelid = r.oid
    UNION ALL
    SELECT concat_ws('|', 'sequence', r.relname, format_type(s.seqtypid, NULL), s.seqstart, s.seqincrement,
                     s.seqmin, s.seqmax, s.seqcache, s.seqcycle, d.deptype, owner.relname, a.attname)
    FROM relations r JOIN pg_sequence s ON r.oid = s.seqrelid
    LEFT JOIN pg_depend d ON d.classid = 'pg_class'::regclass AND d.objid = r.oid
                          AND d.refclassid = 'pg_class'::regclass AND d.deptype IN ('a', 'i')
    LEFT JOIN relations owner ON owner.oid = d.refobjid
    LEFT JOIN pg_attribute a ON a.attrelid = owner.oid AND a.attnum = d.refobjsubid
    UNION ALL
    SELECT concat_ws('|', 'trigger', r.relname, t.tgname)
    FROM relations r JOIN pg_trigger t ON t.tgrelid = r.oid AND NOT t.tgisinternal
    UNION ALL
    SELECT concat_ws('|', 'policy', r.relname, p.polname)
    FROM relations r JOIN pg_policy p ON p.polrelid = r.oid
)
SELECT item FROM inventory ORDER BY item COLLATE "C";
