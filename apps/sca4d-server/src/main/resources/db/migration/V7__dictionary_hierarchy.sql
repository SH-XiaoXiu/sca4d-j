-- 字典增加内部主键、层级、置顶和字典名称多语言。已有字典和选项按键排序后用 1 起的序号回填主键，
-- 应用新建的记录使用雪花标识，不会与回填值冲突。已有选项都是根选项。
ALTER TABLE sys_dictionary ADD COLUMN id BIGINT;
ALTER TABLE sys_dictionary ADD COLUMN i18n JSONB NOT NULL DEFAULT '{}'::jsonb;
ALTER TABLE sys_dictionary ADD COLUMN max_level SMALLINT NOT NULL DEFAULT 1;

UPDATE sys_dictionary AS dictionary
SET id = numbered.id
FROM (
    SELECT dictionary_key, row_number() OVER (ORDER BY dictionary_key) AS id
    FROM sys_dictionary
) AS numbered
WHERE dictionary.dictionary_key = numbered.dictionary_key;

ALTER TABLE sys_dictionary ALTER COLUMN id SET NOT NULL;
ALTER TABLE sys_dictionary DROP CONSTRAINT sys_dictionary_pkey;
ALTER TABLE sys_dictionary ADD PRIMARY KEY (id);
CREATE UNIQUE INDEX uk_sys_dictionary_key ON sys_dictionary (dictionary_key);

ALTER TABLE sys_dictionary_option ADD COLUMN id BIGINT;
ALTER TABLE sys_dictionary_option ADD COLUMN parent_id BIGINT;
ALTER TABLE sys_dictionary_option ADD COLUMN level SMALLINT NOT NULL DEFAULT 1;
ALTER TABLE sys_dictionary_option ADD COLUMN path VARCHAR(1024);
ALTER TABLE sys_dictionary_option ADD COLUMN featured BOOLEAN NOT NULL DEFAULT FALSE;

UPDATE sys_dictionary_option AS option
SET id = numbered.id
FROM (
    SELECT dictionary_key, option_value, row_number() OVER (ORDER BY dictionary_key, option_value) AS id
    FROM sys_dictionary_option
) AS numbered
WHERE option.dictionary_key = numbered.dictionary_key AND option.option_value = numbered.option_value;
UPDATE sys_dictionary_option SET path = '/' || id || '/';

ALTER TABLE sys_dictionary_option ALTER COLUMN id SET NOT NULL;
ALTER TABLE sys_dictionary_option ALTER COLUMN path SET NOT NULL;
ALTER TABLE sys_dictionary_option DROP CONSTRAINT sys_dictionary_option_pkey;
ALTER TABLE sys_dictionary_option ADD PRIMARY KEY (id);

CREATE INDEX idx_sys_dictionary_option_parent
    ON sys_dictionary_option (dictionary_key, parent_id, sort_order, option_value);
CREATE INDEX idx_sys_dictionary_option_path
    ON sys_dictionary_option (path varchar_pattern_ops);
CREATE INDEX idx_sys_dictionary_option_featured
    ON sys_dictionary_option (dictionary_key, sort_order, option_value)
    WHERE featured;

COMMENT ON COLUMN sys_dictionary.id IS '动态字典的内部主键，由应用生成；对外仍使用 dictionary_key 定位';
COMMENT ON COLUMN sys_dictionary.dictionary_key IS '动态字典的全局稳定键，由唯一索引 uk_sys_dictionary_key 保证不重复';
COMMENT ON COLUMN sys_dictionary.label IS '动态字典的默认展示名称，目标 Locale 没有翻译时使用';
COMMENT ON COLUMN sys_dictionary.i18n IS '按 BCP 47 Locale 和 label 字段保存的字典多语言名称';
COMMENT ON COLUMN sys_dictionary.max_level IS '选项允许的最大层级数，1 表示平铺；由应用在写入选项时校验，不建 CHECK';
COMMENT ON COLUMN sys_dictionary_option.id IS '选项的内部主键，由应用生成；管理和层级使用 id，业务数据引用 option_value';
COMMENT ON COLUMN sys_dictionary_option.option_value IS '字典内忽略大小写唯一、创建后不再修改且供代码和接口使用的选项值';
COMMENT ON COLUMN sys_dictionary_option.parent_id IS '父选项的 id，根选项为空；引用本表 id，不使用外键，由应用在事务内保证父选项存在且属于同一字典';
COMMENT ON COLUMN sys_dictionary_option.level IS '选项所在层级，根选项为 1，不得超过所属动态字典的 max_level';
COMMENT ON COLUMN sys_dictionary_option.path IS '从根到本选项的 id 串，含自身，形如 /12/45/；根选项为 /<id>/，用前缀匹配查询整棵子树';
COMMENT ON COLUMN sys_dictionary_option.featured IS '是否置顶展示；置顶项的前置排序由调用方决定';
