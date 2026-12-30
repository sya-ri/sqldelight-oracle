package dev.s7a.sqldelight.oracle.dialects.oracle

import app.cash.sqldelight.core.SqlDelightCompilationUnit
import app.cash.sqldelight.core.SqlDelightDatabaseName
import app.cash.sqldelight.core.SqlDelightDatabaseProperties
import app.cash.sqldelight.core.SqlDelightEnvironment
import app.cash.sqldelight.core.SqlDelightSourceFolder
import app.cash.sqldelight.core.annotators.OptimisticLockCompilerAnnotator
import app.cash.sqldelight.core.lang.MigrationLanguage
import app.cash.sqldelight.core.lang.SqlDelightLanguage
import app.cash.sqldelight.core.lang.SqlDelightQueriesFile
import com.intellij.lang.LanguageParserDefinitions
import com.intellij.psi.PsiDocumentManager
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.io.File
import java.nio.file.Files

class OracleResultColumnTypeTest :
    FunSpec({
        val schema =
            """
            CREATE TABLE emp (
              id NUMBER(10) NOT NULL,
              small_id NUMBER(5) NOT NULL,
              big_id NUMBER(19) NOT NULL,
              name VARCHAR2(100) NOT NULL,
              nickname VARCHAR2(100),
              salary NUMBER(10, 2),
              float_col FLOAT,
              bonus BINARY_DOUBLE,
              raw_col RAW(16),
              embedding VECTOR,
              target_embedding VECTOR NOT NULL,
              hire_date DATE NOT NULL,
              created_ts TIMESTAMP,
              dept_id NUMBER(10),
              fiscal_start DATE,
              periods NUMBER(10),
              fmt VARCHAR2(100),
              nls VARCHAR2(100),
              restated VARCHAR2(20),
              xml_doc XMLTYPE,
              json_doc JSON
            );

            CREATE SEQUENCE emp_seq;
            """.trimIndent()

        fun typeOf(query: String): String {
            val sql = "$schema\n\nresult:\n$query;"
            val columns = oracleResultColumnTypes(sql)
            return columns.single()
        }

        test("resolves Oracle aggregate function result column types exactly") {
            typeOf("SELECT COUNT(*) AS c FROM emp") shouldBe "kotlin.Long"
            typeOf("SELECT SUM(salary) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT AVG(salary) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT MAX(hire_date) AS c FROM emp") shouldBe "java.time.LocalDateTime?"
            typeOf("SELECT MIN(name) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT CORR(salary, bonus) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT CORR_S(salary, bonus) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT CORR_K(id, small_id, 'COEFFICIENT') AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT COVAR_POP(salary, bonus) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT LISTAGG(nickname, ',') WITHIN GROUP (ORDER BY nickname) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT MEDIAN(hire_date) AS c FROM emp") shouldBe "java.time.LocalDateTime?"
            typeOf("SELECT APPROX_MEDIAN(hire_date) AS c FROM emp") shouldBe "java.time.LocalDateTime?"
            typeOf("SELECT JSON_ARRAYAGG(name RETURNING CLOB) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT JSON_OBJECTAGG(KEY name VALUE id RETURNING CLOB) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT PERCENTILE_CONT(0.5) WITHIN GROUP (ORDER BY hire_date) AS c FROM emp") shouldBe "java.time.LocalDateTime?"
            typeOf("SELECT PERCENTILE_DISC(0.5) WITHIN GROUP (ORDER BY hire_date) AS c FROM emp") shouldBe "java.time.LocalDateTime?"
            typeOf("SELECT APPROX_PERCENTILE(0.5) WITHIN GROUP (ORDER BY hire_date) AS c FROM emp") shouldBe "java.time.LocalDateTime?"
            typeOf(
                "SELECT APPROX_PERCENTILE(0.5 DETERMINISTIC, 'ERROR_RATE') WITHIN GROUP (ORDER BY id) AS c FROM emp",
            ) shouldBe "java.math.BigDecimal?"
            typeOf(
                """
                SELECT APPROX_RANK(
                  PARTITION BY dept_id
                  ORDER BY APPROX_SUM(salary) DESC
                ) AS c
                FROM emp
                GROUP BY dept_id
                HAVING APPROX_RANK(
                  PARTITION BY dept_id
                  ORDER BY APPROX_SUM(salary) DESC
                ) <= 10
                """.trimIndent(),
            ) shouldBe "kotlin.Long"
            typeOf(
                """
                SELECT APPROX_RANK(
                  ORDER BY APPROX_COUNT(*) DESC
                ) FILTER (WHERE salary IS NOT NULL) AS c
                FROM emp
                GROUP BY dept_id
                HAVING APPROX_RANK(ORDER BY APPROX_COUNT(*) DESC) <= 10
                """.trimIndent(),
            ) shouldBe "kotlin.Long"
        }

        test("resolves Oracle 26ai datetime bitmap and boolean aggregate types exactly") {
            typeOf("SELECT DATEDIFF('DAY', hire_date, hire_date) AS c FROM emp") shouldBe "java.math.BigDecimal"
            typeOf("SELECT DATEDIFF('DAY', hire_date, created_ts) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT TIMESTAMPDIFF('DAY', hire_date, hire_date) AS c FROM emp") shouldBe "java.math.BigDecimal"
            typeOf("SELECT TIMESTAMPDIFF('DAY', created_ts, hire_date) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT BITMAP_BIT_POSITION(id) AS c FROM emp") shouldBe "java.math.BigDecimal"
            typeOf("SELECT BITMAP_BIT_POSITION(dept_id) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT BITMAP_BUCKET_NUMBER(id) AS c FROM emp") shouldBe "java.math.BigDecimal"
            typeOf("SELECT BITMAP_BUCKET_NUMBER(dept_id) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT BITMAP_CONSTRUCT_AGG(id) AS c FROM emp") shouldBe "kotlin.ByteArray?"
            typeOf("SELECT BITMAP_COUNT(raw_col) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT BITMAP_OR_AGG(raw_col) AS c FROM emp") shouldBe "kotlin.ByteArray?"
            typeOf("SELECT EVERY(id > 0) AS c FROM emp") shouldBe "kotlin.Boolean?"
            typeOf("SELECT BOOLEAN_AND_AGG(id > 0) AS c FROM emp") shouldBe "kotlin.Boolean?"
        }

        test("resolves Oracle approximate detail and conversion types exactly") {
            typeOf("SELECT APPROX_COUNT_DISTINCT_DETAIL(id) AS c FROM emp") shouldBe "kotlin.ByteArray?"
            typeOf("SELECT APPROX_COUNT_DISTINCT_DETAIL(dept_id) AS c FROM emp") shouldBe "kotlin.ByteArray?"
            typeOf("SELECT APPROX_PERCENTILE_DETAIL(id) AS c FROM emp") shouldBe "kotlin.ByteArray?"
            typeOf("SELECT APPROX_PERCENTILE_DETAIL(dept_id) AS c FROM emp") shouldBe "kotlin.ByteArray?"
            typeOf("SELECT TO_APPROX_COUNT_DISTINCT(APPROX_COUNT_DISTINCT_DETAIL(id)) AS c FROM emp") shouldBe
                "java.math.BigDecimal?"
            typeOf("SELECT TO_APPROX_PERCENTILE(APPROX_PERCENTILE_DETAIL(id), 0.5, 'NUMBER') AS c FROM emp") shouldBe
                "java.math.BigDecimal?"

            val inlineViewSql =
                """
                CREATE TABLE audit_approx (
                  id NUMBER(10) NOT NULL
                );

                countAggregate:
                SELECT APPROX_COUNT_DISTINCT_AGG(detail) AS value
                FROM (
                  SELECT APPROX_COUNT_DISTINCT_DETAIL(id) AS detail
                  FROM audit_approx
                );

                percentileAggregate:
                SELECT APPROX_PERCENTILE_AGG(detail) AS value
                FROM (
                  SELECT APPROX_PERCENTILE_DETAIL(id) AS detail
                  FROM audit_approx
                );
                """.trimIndent()

            oracleResultColumnTypes(inlineViewSql) shouldBe listOf("kotlin.ByteArray?", "kotlin.ByteArray?")
        }

        test("compiles predicates referencing columns with Kotlin adapters") {
            val sql =
                """
                CREATE TABLE t (
                  id VARCHAR2(20) NOT NULL PRIMARY KEY,
                  flg NUMBER(1, 0) AS kotlin.Boolean,
                  shop_code VARCHAR2(20) AS com.example.ShopCode
                );

                byBooleanLiteral:
                SELECT id FROM t WHERE flg = 0;

                byBooleanParameter:
                SELECT id FROM t WHERE flg = :flag;

                byBooleanNull:
                SELECT id FROM t WHERE flg IS NULL;

                byCoalescedBoolean:
                SELECT id FROM t WHERE COALESCE(flg, 0) = 0;

                byValueClassLiteral:
                SELECT id FROM t WHERE shop_code = '612';

                byValueClassParameter:
                SELECT id FROM t WHERE shop_code = :shop;
                """.trimIndent()

            oracleResultColumnTypes(sql) shouldBe List(6) { "kotlin.String" }
        }

        test("resolves quoted-qualified Oracle result column types exactly") {
            val sql =
                """
                CREATE TABLE quoted_employees (
                  id NUMBER(10) NOT NULL,
                  name VARCHAR2(100) NOT NULL,
                  nickname VARCHAR2(100)
                );

                quotedQualified:
                SELECT "e"."name", "e"."nickname"
                FROM quoted_employees "e"
                WHERE "e"."id" = 1
                ORDER BY "e"."name";
                """.trimIndent()

            oracleResultColumnTypes(sql) shouldBe listOf("kotlin.String", "kotlin.String?")
        }

        test("resolves Oracle generated column result types from expressions exactly") {
            val sql =
                """
                CREATE TABLE generated_accounts (
                  account_id NUMBER(10) NOT NULL,
                  first_name VARCHAR2(64) NOT NULL,
                  last_name VARCHAR2(64),
                  display_name NUMBER(10) GENERATED ALWAYS AS (first_name || ' ' || last_name) VIRTUAL,
                  search_name NUMBER(10) AS (UPPER(first_name)) VIRTUAL,
                  next_account_id VARCHAR2(64) AS (account_id + 1) VIRTUAL,
                  nullable_account_id VARCHAR2(64) AS (account_id + nullable_bonus) VIRTUAL,
                  nullable_bonus NUMBER(10)
                );

                selectGenerated:
                SELECT display_name, search_name, next_account_id, nullable_account_id
                FROM generated_accounts;
                """.trimIndent()

            oracleResultColumnTypes(sql) shouldBe
                listOf(
                    "kotlin.String",
                    "kotlin.String",
                    "kotlin.Long",
                    "kotlin.Long?",
                )
        }

        test("preserves Oracle normal column result types alongside generated columns exactly") {
            val sql =
                """
                CREATE TABLE generated_accounts (
                  account_id NUMBER(10) NOT NULL,
                  first_name VARCHAR2(64) NOT NULL,
                  last_name VARCHAR2(64),
                  display_name VARCHAR2(129) GENERATED ALWAYS AS (first_name || ' ' || last_name) VIRTUAL,
                  next_account_id NUMBER(10) AS (account_id + 1) VIRTUAL NOT NULL
                );

                selectGenerated:
                SELECT account_id, last_name, display_name, next_account_id
                FROM generated_accounts;
                """.trimIndent()

            oracleResultColumnTypes(sql) shouldBe
                listOf(
                    "kotlin.Long",
                    "kotlin.String?",
                    "kotlin.String",
                    "kotlin.Long",
                )
        }

        test("resolves Oracle scalar function result column types exactly") {
            typeOf("SELECT ABS(salary) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT float_col AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT MOD(id, 2) AS c FROM emp") shouldBe "kotlin.Long"
            typeOf("SELECT ROUND(salary, 2) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT TO_CHAR(hire_date) AS c FROM emp") shouldBe "kotlin.String"
            typeOf("SELECT LENGTH(name) AS c FROM emp") shouldBe "kotlin.Long"
            typeOf("SELECT LENGTHB(name) AS c FROM emp") shouldBe "kotlin.Long"
            typeOf("SELECT LENGTHC(nickname) AS c FROM emp") shouldBe "kotlin.Long?"
            typeOf("SELECT INSTR2(name, 'A') AS c FROM emp") shouldBe "kotlin.Long"
            typeOf("SELECT INSTR4(nickname, 'A') AS c FROM emp") shouldBe "kotlin.Long?"
            typeOf("SELECT SUBSTR(name, 1, 3) AS c FROM emp") shouldBe "kotlin.String"
            typeOf("SELECT SUBSTRB(name, 1, 3) AS c FROM emp") shouldBe "kotlin.String"
            typeOf("SELECT SUBSTRC(nickname, 1, 3) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT LENGTH(nickname) AS c FROM emp") shouldBe "kotlin.Long?"
            typeOf("SELECT UPPER(nickname) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT SUBSTR(nickname, 1, 3) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT NVL(name, 'x') AS c FROM emp") shouldBe "kotlin.String"
            typeOf("SELECT NVL(id, name) AS c FROM emp") shouldBe "kotlin.Long"
            typeOf("SELECT NVL(nickname, id) AS c FROM emp") shouldBe "kotlin.String"
            typeOf("SELECT NVL(NULL, id) AS c FROM emp") shouldBe "kotlin.Long"
            typeOf("SELECT NVL2(name, salary, 0) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT NVL2(name, id, dept_id) AS c FROM emp") shouldBe "kotlin.Long"
            typeOf("SELECT NVL2(nickname, id, dept_id) AS c FROM emp") shouldBe "kotlin.Long?"
            typeOf("SELECT COALESCE(salary, 0) AS c FROM emp") shouldBe "java.math.BigDecimal"
            typeOf("SELECT TO_CHAR(created_ts) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT TO_NUMBER(nickname) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT NULLIF(id, small_id) AS c FROM emp") shouldBe "kotlin.Long?"
            typeOf("SELECT DECODE(name, 'A', id) AS c FROM emp") shouldBe "kotlin.Long?"
            typeOf("SELECT DECODE(name, 'A', id, small_id) AS c FROM emp") shouldBe "kotlin.Long"
            typeOf("SELECT DECODE(name, 'A', salary, 0) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT DECODE(name, 'A', id, dept_id) AS c FROM emp") shouldBe "kotlin.Long?"
            typeOf("SELECT GREATEST(id, dept_id) AS c FROM emp") shouldBe "kotlin.Long?"
            typeOf("SELECT EXTRACT(YEAR FROM hire_date) AS c FROM emp") shouldBe "java.math.BigDecimal"
            typeOf("SELECT CASE WHEN dept_id IS NULL THEN name ELSE nickname END AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT CASE name WHEN 'A' THEN id ELSE dept_id END AS c FROM emp") shouldBe "kotlin.Long?"
            typeOf("SELECT CASE WHEN dept_id IS NULL THEN id ELSE NULL END AS c FROM emp") shouldBe "kotlin.Long?"
            typeOf("SELECT CASE WHEN dept_id IS NULL THEN NULL ELSE name END AS c FROM emp") shouldBe "kotlin.String?"
        }

        test("resolves Oracle row etag result types exactly") {
            typeOf("SELECT SYS_ROW_ETAG(id, dept_id) AS c FROM emp") shouldBe "kotlin.ByteArray"
            typeOf("SELECT SYS_ROW_ETAG(e.id, e.dept_id) AS c FROM emp e") shouldBe "kotlin.ByteArray"
            typeOf("SELECT SYS_ROW_ETAG(dept_id, id) AS c FROM emp") shouldBe "kotlin.ByteArray"
            typeOf("SELECT SYS_ROW_ETAG(nickname, dept_id) AS c FROM emp") shouldBe "kotlin.ByteArray"
        }

        test("propagates Oracle function result column nullability exactly") {
            typeOf("SELECT ROUND(id, 2) AS c FROM emp") shouldBe "java.math.BigDecimal"
            typeOf("SELECT ROUND(salary, 2) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT ROUND_TIES_TO_EVEN(id, -2) AS c FROM emp") shouldBe "java.math.BigDecimal"
            typeOf("SELECT ROUND_TIES_TO_EVEN(salary, 2) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT SIGN(salary) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT COSH(id) AS c FROM emp") shouldBe "kotlin.Long"
            typeOf("SELECT SINH(salary) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT TANH(bonus) AS c FROM emp") shouldBe "kotlin.Double?"
            typeOf("SELECT SIN(id) AS c FROM emp") shouldBe "kotlin.Long"
            typeOf("SELECT COS(salary) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT TAN(bonus) AS c FROM emp") shouldBe "kotlin.Double?"
            typeOf("SELECT ASIN(id) AS c FROM emp") shouldBe "kotlin.Long"
            typeOf("SELECT ACOS(salary) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT ATAN(bonus) AS c FROM emp") shouldBe "kotlin.Double?"
            typeOf("SELECT SQRT(salary) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT LN(salary) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT EXP(salary) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT LOG(id, small_id) AS c FROM emp") shouldBe "java.math.BigDecimal"
            typeOf("SELECT ATAN2(id, small_id) AS c FROM emp") shouldBe "java.math.BigDecimal"
            typeOf("SELECT BITAND(dept_id, 1) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT MOD(salary, 2) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT REMAINDER(salary, 2) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT POWER(salary, 2) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT NANVL(bonus, salary) AS c FROM emp") shouldBe "kotlin.Double?"
            typeOf("SELECT WIDTH_BUCKET(salary, 0, 100, 10) AS c FROM emp") shouldBe "kotlin.Long?"
            typeOf("SELECT TRUNC(created_ts) AS c FROM emp") shouldBe "java.time.LocalDateTime?"
            typeOf("SELECT ADD_MONTHS(created_ts, 1) AS c FROM emp") shouldBe "java.time.LocalDateTime?"
            typeOf("SELECT LAST_DAY(created_ts) AS c FROM emp") shouldBe "java.time.LocalDateTime?"
            typeOf("SELECT NEXT_DAY(created_ts, 'MONDAY') AS c FROM emp") shouldBe "java.time.LocalDateTime?"
            typeOf("SELECT MONTHS_BETWEEN(hire_date, created_ts) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT EXTRACT(YEAR FROM created_ts) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT CHR(dept_id) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT NCHR(dept_id) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT SOUNDEX(nickname) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT TO_CLOB(nickname) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT TO_NCLOB(nickname) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT TO_LOB(nickname) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT TO_BLOB(raw_col) AS c FROM emp") shouldBe "kotlin.ByteArray?"
            typeOf("SELECT HEXTORAW(nickname) AS c FROM emp") shouldBe "kotlin.ByteArray?"
            typeOf("SELECT RAWTONHEX(raw_col) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT RAWTOHEX(raw_col) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT NLSSORT(nickname) AS c FROM emp") shouldBe "kotlin.ByteArray?"
            typeOf("SELECT STANDARD_HASH(nickname) AS c FROM emp") shouldBe "kotlin.ByteArray?"
            typeOf("SELECT NLS_CHARSET_ID(nickname) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT NLS_CHARSET_NAME(dept_id) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT NLS_CHARSET_DECL_LEN(periods, dept_id) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT NLS_COLLATION_ID(nickname) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT NLS_COLLATION_NAME(dept_id) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT CHARTOROWID(nickname) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT ROWIDTOCHAR(nickname) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT ROWIDTONCHAR(nickname) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT RAW_TO_UUID(raw_col) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT UUID_TO_RAW(nickname) AS c FROM emp") shouldBe "kotlin.ByteArray?"
            typeOf("SELECT UNISTR(nickname) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT BIN_TO_NUM(dept_id, 0) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT GREATEST(id, small_id) AS c FROM emp") shouldBe "kotlin.Long"
            typeOf("SELECT GREATEST(id, dept_id) AS c FROM emp") shouldBe "kotlin.Long?"
            typeOf("SELECT LEAST(id, dept_id) AS c FROM emp") shouldBe "kotlin.Long?"
        }

        test("resolves Oracle time bucket result types from datetime input exactly") {
            typeOf(
                "SELECT TIME_BUCKET(DATE '2022-06-29', INTERVAL '5' YEAR, DATE '2000-01-01') AS c FROM emp",
            ) shouldBe "java.time.LocalDateTime"
            typeOf(
                "SELECT TIME_BUCKET(created_ts, INTERVAL '1' DAY, TIMESTAMP '2000-01-01 00:00:00') AS c FROM emp",
            ) shouldBe "java.time.LocalDateTime?"
            typeOf(
                "SELECT TIME_BUCKET(CAST(hire_date AS TIMESTAMP WITH TIME ZONE), INTERVAL '1' DAY, CAST(hire_date AS TIMESTAMP WITH TIME ZONE)) AS c FROM emp",
            ) shouldBe "java.time.OffsetDateTime"
            typeOf(
                "SELECT TIME_BUCKET(id, INTERVAL '60' SECOND, 0) AS c FROM emp",
            ) shouldBe "java.math.BigDecimal"
        }

        test("resolves Oracle container identity function result types exactly") {
            typeOf("SELECT CON_ID_TO_CON_NAME(1) AS c FROM emp") shouldBe "kotlin.String"
            typeOf("SELECT CON_ID_TO_DBID(id) AS c FROM emp") shouldBe "java.math.BigDecimal"
            typeOf("SELECT CON_ID_TO_GUID(dept_id) AS c FROM emp") shouldBe "kotlin.ByteArray?"
            typeOf("SELECT CON_ID_TO_UID(:container_id) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT CON_ID_TO_GUID(?) AS c FROM emp") shouldBe "kotlin.ByteArray?"
        }

        test("resolves Oracle CAST result column types exactly") {
            typeOf("SELECT CAST(salary AS NUMBER(5)) AS c FROM emp") shouldBe "kotlin.Int?"
            typeOf("SELECT CAST(dept_id AS VARCHAR2(20)) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT CAST(id AS VARCHAR2(20)) AS c FROM emp") shouldBe "kotlin.String"
            typeOf("SELECT CAST(name AS DATE) AS c FROM emp") shouldBe "java.time.LocalDateTime"
            typeOf("SELECT CAST(name AS DATE DEFAULT NULL ON CONVERSION ERROR) AS c FROM emp") shouldBe
                "java.time.LocalDateTime?"
            typeOf("SELECT CAST(hire_date AS TIMESTAMP WITH TIME ZONE) AS c FROM emp") shouldBe "java.time.OffsetDateTime"
            typeOf("SELECT XMLCAST(xml_doc AS NUMBER) AS c FROM emp") shouldBe
                "java.math.BigDecimal?"
        }

        test("resolves Oracle TREAT result column types exactly") {
            typeOf("SELECT TREAT(json_doc AS JSON) AS c FROM emp") shouldBe "kotlin.String?"
        }

        test("resolves Oracle JSON id operator result column types exactly") {
            typeOf("SELECT JSON_ID('OID') AS c FROM emp") shouldBe "kotlin.ByteArray"
        }

        test("resolves Oracle shard chunk id operator result column types exactly") {
            typeOf("SELECT SHARD_CHUNK_ID(NULL, name, id) AS c FROM emp") shouldBe "java.math.BigDecimal"
        }

        test("resolves Oracle hierarchical operator result column types exactly") {
            typeOf("SELECT CONNECT_BY_ROOT name AS c FROM emp CONNECT BY PRIOR id = dept_id") shouldBe "kotlin.String"
            typeOf("SELECT CONNECT_BY_ROOT nickname AS c FROM emp CONNECT BY PRIOR id = dept_id") shouldBe "kotlin.String?"
        }

        test("resolves Oracle pivot result column types exactly") {
            typeOf(
                """
                SELECT pivoted_orders.id AS c
                FROM emp PIVOT (
                  COUNT(*) AS order_count
                  FOR name IN ('WEST' AS west)
                ) pivoted_orders
                """.trimIndent(),
            ) shouldBe "kotlin.Long"
            typeOf(
                """
                SELECT pivoted_orders.west_order_count AS c
                FROM emp PIVOT (
                  COUNT(*) AS order_count
                  FOR name IN ('WEST' AS west)
                ) pivoted_orders
                """.trimIndent(),
            ) shouldBe "kotlin.Long"
            typeOf(
                """
                SELECT pivoted_orders.west AS c
                FROM emp PIVOT (
                  SUM(salary)
                  FOR name IN ('WEST' AS west)
                ) pivoted_orders
                """.trimIndent(),
            ) shouldBe "java.math.BigDecimal?"
            typeOf(
                """
                SELECT pivoted_orders.west_total_salary AS c
                FROM emp PIVOT (
                  SUM(NVL(salary, 0)) AS total_salary
                  FOR name IN ('WEST' AS west)
                ) pivoted_orders
                """.trimIndent(),
            ) shouldBe "java.math.BigDecimal?"
        }

        test("resolves Oracle unpivot result column types exactly") {
            typeOf(
                """
                SELECT unpivoted_orders.id AS c
                FROM emp UNPIVOT (
                  amount FOR amount_type IN (salary AS 'SALARY', dept_id AS 'DEPT')
                ) unpivoted_orders
                """.trimIndent(),
            ) shouldBe "kotlin.Long"
            typeOf(
                """
                SELECT unpivoted_orders.amount AS c
                FROM emp UNPIVOT (
                  amount FOR amount_type IN (salary AS 'SALARY', dept_id AS 'DEPT')
                ) unpivoted_orders
                """.trimIndent(),
            ) shouldBe "java.math.BigDecimal?"
            typeOf(
                """
                SELECT unpivoted_orders.amount_type AS c
                FROM emp UNPIVOT (
                  amount FOR amount_type IN (salary AS 'SALARY', dept_id AS 'DEPT')
                ) unpivoted_orders
                """.trimIndent(),
            ) shouldBe "kotlin.String"
        }

        test("resolves Oracle composite unpivot result column types exactly") {
            typeOf(
                """
                SELECT unpivoted_orders.metric_id AS c
                FROM emp UNPIVOT (
                  (metric_id, metric_salary)
                  FOR metric_name IN ((id, salary) AS 'BASE')
                ) unpivoted_orders
                """.trimIndent(),
            ) shouldBe "kotlin.Long?"
            typeOf(
                """
                SELECT unpivoted_orders.metric_salary AS c
                FROM emp UNPIVOT (
                  (metric_id, metric_salary)
                  FOR metric_name IN ((id, salary) AS 'BASE')
                ) unpivoted_orders
                """.trimIndent(),
            ) shouldBe "java.math.BigDecimal?"
        }

        test("resolves Oracle row pattern result column types exactly") {
            typeOf(
                """
                SELECT matched_orders.match_id AS c
                FROM emp MATCH_RECOGNIZE (
                  ORDER BY id
                  MEASURES id AS match_id
                  ONE ROW PER MATCH
                  PATTERN (matched_row)
                  DEFINE matched_row AS id > 0
                ) matched_orders
                """.trimIndent(),
            ) shouldBe "kotlin.Long"
            typeOf(
                """
                SELECT matched_orders.name AS c
                FROM emp MATCH_RECOGNIZE (
                  ORDER BY id
                  MEASURES id AS match_id
                  ALL ROWS PER MATCH
                  PATTERN (matched_row)
                  DEFINE matched_row AS id > 0
                ) matched_orders
                """.trimIndent(),
            ) shouldBe "kotlin.String"
            typeOf(
                """
                SELECT matched_orders.match_type AS c
                FROM emp MATCH_RECOGNIZE (
                  ORDER BY id
                  MEASURES CLASSIFIER() AS match_type, ROW_NUMBER() AS match_row_number
                  ALL ROWS PER MATCH
                  PATTERN (matched_row)
                  DEFINE matched_row AS id > 0
                ) matched_orders
                """.trimIndent(),
            ) shouldBe "kotlin.String"
            typeOf(
                """
                SELECT matched_orders.match_row_number AS c
                FROM emp MATCH_RECOGNIZE (
                  ORDER BY id
                  MEASURES CLASSIFIER() AS match_type, ROW_NUMBER() AS match_row_number
                  ALL ROWS PER MATCH
                  PATTERN (matched_row)
                  DEFINE matched_row AS id > 0
                ) matched_orders
                """.trimIndent(),
            ) shouldBe "kotlin.Long"
        }

        test("resolves Oracle collection table result column types exactly") {
            typeOf(
                """
                SELECT COLUMN_VALUE AS c
                FROM TABLE(ODCINUMBERLIST(1, 2))
                """.trimIndent(),
            ) shouldBe "java.math.BigDecimal"
            typeOf(
                """
                SELECT numbers.COLUMN_VALUE AS c
                FROM TABLE(ODCINUMBERLIST(1, 2)) numbers
                """.trimIndent(),
            ) shouldBe "java.math.BigDecimal"
            typeOf(
                """
                SELECT names.COLUMN_VALUE AS c
                FROM TABLE(SYS.ODCIVARCHAR2LIST('SCOTT', 'SMITH')) names
                """.trimIndent(),
            ) shouldBe "kotlin.String"
        }

        test("resolves Oracle values table result column types exactly") {
            typeOf(
                """
                SELECT value_employees.employee_id AS c
                FROM (
                  VALUES (1, 'SCOTT'),
                         (2, 'SMITH')
                ) value_employees (employee_id, first_name)
                """.trimIndent(),
            ) shouldBe "kotlin.Long"
            typeOf(
                """
                SELECT value_employees.first_name AS c
                FROM (
                  VALUES (1, 'SCOTT'),
                         (2, 'SMITH')
                ) value_employees (employee_id, first_name)
                """.trimIndent(),
            ) shouldBe "kotlin.String"
            typeOf(
                """
                SELECT value_names.first_name AS c
                FROM (
                  VALUES (nq'[SCOTT]'),
                         (nq'[SMITH]')
                ) value_names (first_name)
                """.trimIndent(),
            ) shouldBe "kotlin.String"
            typeOf(
                """
                SELECT value_amounts.amount AS c
                FROM (
                  VALUES (1),
                         (1.5)
                ) value_amounts (amount)
                """.trimIndent(),
            ) shouldBe "java.math.BigDecimal"
        }

        test("propagates Oracle values table column nullability exactly") {
            typeOf(
                """
                SELECT value_employees.employee_id AS c
                FROM (
                  VALUES (1, 'SCOTT'),
                         (NULL, NULL)
                ) value_employees (employee_id, first_name)
                """.trimIndent(),
            ) shouldBe "kotlin.Long?"
            typeOf(
                """
                SELECT value_employees.first_name AS c
                FROM (
                  VALUES (1, 'SCOTT'),
                         (NULL, NULL)
                ) value_employees (employee_id, first_name)
                """.trimIndent(),
            ) shouldBe "kotlin.String?"
        }

        test("resolves Oracle inline external table result column types exactly") {
            val externalTable =
                """
                FROM EXTERNAL ((
                  order_id NUMBER(12) NOT NULL,
                  order_total NUMBER(12, 2),
                  ordered_at TIMESTAMP(6),
                  source_name VARCHAR2(100) NOT NULL
                ) TYPE ORACLE_LOADER
                  DEFAULT DIRECTORY data_dir
                  LOCATION ('orders.csv')
                ) external_orders
                """.trimIndent()

            typeOf("SELECT external_orders.order_id AS c $externalTable") shouldBe "kotlin.Long"
            typeOf("SELECT external_orders.order_total AS c $externalTable") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT external_orders.ordered_at AS c $externalTable") shouldBe "java.time.LocalDateTime?"
            typeOf("SELECT external_orders.source_name AS c $externalTable") shouldBe "kotlin.String"
        }

        test("resolves Oracle containers table result column types exactly") {
            typeOf(
                """
                SELECT container_emp.CON_ID AS c
                FROM CONTAINERS(emp) container_emp
                """.trimIndent(),
            ) shouldBe "kotlin.Long"
        }

        test("resolves Oracle shards table result column types exactly") {
            typeOf(
                """
                SELECT shard_emp.ORA_SHARDSPACE_NAME AS c
                FROM SHARDS(emp) shard_emp
                """.trimIndent(),
            ) shouldBe "kotlin.String"
        }

        test("resolves Oracle XMLTABLE default result column types exactly") {
            typeOf(
                """
                SELECT warehouse_xml.COLUMN_VALUE AS c
                FROM XMLTABLE('/Warehouse' PASSING XMLTYPE('<Warehouse/>')) warehouse_xml
                """.trimIndent(),
            ) shouldBe "kotlin.String"
        }

        test("resolves Oracle XMLTABLE explicit result column types exactly") {
            typeOf(
                """
                SELECT warehouse_xml.line_number AS c
                FROM XMLTABLE(
                  '/Warehouse'
                  PASSING XMLTYPE('<Warehouse/>')
                  COLUMNS
                    line_number FOR ORDINALITY,
                    updated_at TIMESTAMP WITH TIME ZONE PATH 'UpdatedAt'
                ) warehouse_xml
                """.trimIndent(),
            ) shouldBe "kotlin.Long"
            typeOf(
                """
                SELECT warehouse_xml.updated_at AS c
                FROM XMLTABLE(
                  '/Warehouse'
                  PASSING XMLTYPE('<Warehouse/>')
                  COLUMNS
                    line_number FOR ORDINALITY,
                    updated_at TIMESTAMP WITH TIME ZONE PATH 'UpdatedAt'
                ) warehouse_xml
                """.trimIndent(),
            ) shouldBe "java.time.OffsetDateTime?"
        }

        test("resolves Oracle JSON_TABLE result column types exactly") {
            typeOf(
                """
                SELECT item.line_number AS c
                FROM emp,
                  JSON_TABLE(
                    json_doc,
                    '$'
                    COLUMNS (
                      line_number FOR ORDINALITY,
                      item_name VARCHAR2(100) PATH '$.name'
                    )
                  ) item
                """.trimIndent(),
            ) shouldBe "kotlin.Long"
            typeOf(
                """
                SELECT item.item_name AS c
                FROM emp,
                  JSON_TABLE(
                    json_doc,
                    '$'
                    COLUMNS (
                      line_number FOR ORDINALITY,
                      item_name VARCHAR2(100) PATH '$.name'
                    )
                  ) item
                """.trimIndent(),
            ) shouldBe "kotlin.String?"
            typeOf(
                """
                SELECT item.item_name AS c
                FROM emp,
                  JSON_TABLE(
                    json_doc,
                    '$'
                    COLUMNS (
                      item_name PATH '$.name'
                    )
                  ) item
                """.trimIndent(),
            ) shouldBe "kotlin.String?"
        }

        test("resolves Oracle GRAPH_TABLE documented result column types exactly") {
            val graphTable =
                """
                FROM GRAPH_TABLE (
                  employees_graph
                  MATCH path1 = (employee IS employee_node) -[works_at IS works_at_edge]-> (department IS department_node)
                  ONE ROW PER STEP (employee, works_at, department)
                  COLUMNS (
                    MATCHNUM() AS match_number,
                    PATH_NAME() AS path_name,
                    ELEMENT_NUMBER(works_at) AS edge_number,
                    VERTEX_ID(employee) AS employee_vertex_id,
                    EDGE_ID(works_at) AS works_at_edge_id,
                    COUNT(EDGE_ID(works_at)) AS edge_count,
                    employee IS SOURCE OF works_at AS employee_is_source,
                    department IS DESTINATION OF works_at AS department_is_destination,
                    PROPERTY_EXISTS(employee, name) AS employee_has_name
                  )
                ) graph_steps
                """.trimIndent()

            typeOf("SELECT graph_steps.match_number AS c $graphTable") shouldBe "kotlin.Long"
            typeOf("SELECT graph_steps.path_name AS c $graphTable") shouldBe "kotlin.String?"
            typeOf("SELECT graph_steps.edge_number AS c $graphTable") shouldBe "kotlin.Long?"
            typeOf("SELECT graph_steps.employee_vertex_id AS c $graphTable") shouldBe "kotlin.String?"
            typeOf("SELECT graph_steps.works_at_edge_id AS c $graphTable") shouldBe "kotlin.String?"
            typeOf("SELECT graph_steps.edge_count AS c $graphTable") shouldBe "kotlin.Long"
            typeOf("SELECT graph_steps.employee_is_source AS c $graphTable") shouldBe "kotlin.Boolean?"
            typeOf("SELECT graph_steps.department_is_destination AS c $graphTable") shouldBe "kotlin.Boolean?"
            typeOf("SELECT graph_steps.employee_has_name AS c $graphTable") shouldBe "kotlin.Boolean?"
        }

        test("leaves Oracle GRAPH_TABLE metadata-dependent result columns untyped") {
            val sql =
                """
                $schema

                result:
                SELECT graph_employees.employee_name AS c
                FROM GRAPH_TABLE (
                  employees_graph
                  MATCH (employee IS employee_node)
                  COLUMNS (employee.name AS employee_name)
                ) graph_employees;
                """.trimIndent()
            shouldThrow<IllegalStateException> {
                oracleResultColumnTypes(sql)
            }
        }

        test("resolves Oracle XML root result column types exactly") {
            typeOf("SELECT XMLROOT(XMLTYPE('<Warehouse/>'), VERSION NO VALUE) AS c FROM emp") shouldBe "kotlin.String"
        }

        test("resolves Oracle XMLELEMENT EVALNAME result column types exactly") {
            typeOf("SELECT XMLELEMENT(EVALNAME 'dynamic_name', name) AS c FROM emp") shouldBe "kotlin.String"
            typeOf("SELECT XMLELEMENT(EVALNAME name, nickname) AS c FROM emp") shouldBe "kotlin.String"
            typeOf("SELECT XMLELEMENT(EVALNAME CAST(name AS VARCHAR2(30)), name) AS c FROM emp") shouldBe "kotlin.String"
        }

        test("propagates Oracle XML and file locator nullability exactly") {
            typeOf("SELECT XMLTYPE(nickname) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT BFILENAME(nickname, name) AS c FROM emp") shouldBe "kotlin.ByteArray?"
        }

        test("resolves Oracle XML query null-returning result column types exactly") {
            typeOf("SELECT XMLQUERY('/Warehouse' PASSING xml_doc RETURNING CONTENT NULL ON EMPTY) AS c FROM emp") shouldBe
                "kotlin.String?"
        }

        test("resolves Oracle XML serialization input nullability exactly") {
            typeOf("SELECT XMLSERIALIZE(CONTENT xml_doc AS CLOB) AS c FROM emp") shouldBe "kotlin.String?"
        }

        test("propagates Oracle XML function nullability exactly") {
            typeOf("SELECT XMLDIFF(xml_doc, XMLTYPE('<Warehouse/>')) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT XMLPATCH(xml_doc, XMLTYPE('<Warehouse/>')) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT XMLTRANSFORM(xml_doc, XMLTYPE('<Warehouse/>')) AS c FROM emp") shouldBe "kotlin.String?"
        }

        test("resolves Oracle XML path condition result column types exactly") {
            typeOf("SELECT EQUALS_PATH(xml_doc, '/Warehouse') AS c FROM emp") shouldBe "java.math.BigDecimal"
            typeOf("SELECT UNDER_PATH(xml_doc, '/Warehouse', 1, 2) AS c FROM emp") shouldBe "java.math.BigDecimal"
        }

        test("resolves Oracle data quality operator result column types exactly") {
            typeOf("SELECT FUZZY_MATCH(LEVENSHTEIN, name, nickname) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT PHONIC_ENCODE(DOUBLE_METAPHONE, nickname) AS c FROM emp") shouldBe "kotlin.String?"
        }

        test("resolves Oracle condition result column types exactly") {
            typeOf("SELECT NOT TRUE AS c FROM emp") shouldBe "kotlin.Boolean"
            typeOf("SELECT (TRUE IS NOT UNKNOWN) AS c FROM emp") shouldBe "kotlin.Boolean"
            typeOf("SELECT name LIKEC 'A%' AS c FROM emp") shouldBe "kotlin.Boolean"
            typeOf("SELECT name LIKE2 'A%' AS c FROM emp") shouldBe "kotlin.Boolean"
            typeOf("SELECT name LIKE4 'A%' AS c FROM emp") shouldBe "kotlin.Boolean"
            typeOf("SELECT bonus IS NAN AS c FROM emp") shouldBe "kotlin.Boolean"
            typeOf("SELECT bonus IS NOT INFINITE AS c FROM emp") shouldBe "kotlin.Boolean"
            typeOf("SELECT json_doc IS JSON AS c FROM emp") shouldBe "kotlin.Boolean"
            typeOf("SELECT json_doc IS NOT JSON AS c FROM emp") shouldBe "kotlin.Boolean"
            typeOf("SELECT XMLEXISTS('/Warehouse' PASSING xml_doc) AS c FROM emp") shouldBe "kotlin.Boolean"
            typeOf("SELECT id ^= dept_id AS c FROM emp") shouldBe "kotlin.Boolean"
            typeOf("SELECT ODCINUMBERLIST(1, 2) IS NOT EMPTY AS c FROM emp") shouldBe "kotlin.Boolean"
            typeOf("SELECT 1 MEMBER OF ODCINUMBERLIST(1, 2) AS c FROM emp") shouldBe "kotlin.Boolean"
            typeOf("SELECT ODCINUMBERLIST(1) SUBMULTISET OF ODCINUMBERLIST(1, 2) AS c FROM emp") shouldBe
                "kotlin.Boolean"
        }

        test("resolves Oracle SQL JSON null-returning result column types exactly") {
            typeOf("SELECT JSON_VALUE(name, '${'$'}.id' RETURNING NUMBER) AS c FROM emp") shouldBe
                "java.math.BigDecimal?"
            typeOf("SELECT JSON_QUERY(name, '${'$'}.items' RETURNING CLOB) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT JSON_VALUE(name, '${'$'}.id' RETURNING NUMBER NULL ON EMPTY) AS c FROM emp") shouldBe
                "java.math.BigDecimal?"
            typeOf("SELECT JSON_QUERY(name, '${'$'}.items' RETURNING CLOB NULL ON ERROR) AS c FROM emp") shouldBe
                "kotlin.String?"
            typeOf("SELECT JSON_SERIALIZE(name RETURNING CLOB NULL ON ERROR) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT JSON_MERGEPATCH(name, restated RETURNING CLOB NULL ON ERROR) AS c FROM emp") shouldBe
                "kotlin.String?"
        }

        test("resolves Oracle end user context JSON path result types exactly") {
            typeOf("SELECT ORA_END_USER_CONTEXT.username AS c FROM dual") shouldBe "kotlin.String?"
            typeOf("SELECT ORA_END_USER_CONTEXT.USER.TOKEN.iss AS c FROM dual") shouldBe "kotlin.String?"
            typeOf("SELECT ORA_END_USER_CONTEXT AS c FROM dual") shouldBe "kotlin.String?"
        }

        test("resolves Oracle SQL JSON input nullability exactly") {
            typeOf("SELECT JSON_VALUE(nickname, '${'$'}.id' RETURNING NUMBER) AS c FROM emp") shouldBe
                "java.math.BigDecimal?"
            typeOf("SELECT JSON_QUERY(nickname, '${'$'}.items' RETURNING CLOB) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT JSON_MERGEPATCH(name, restated RETURNING CLOB) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT JSON_TRANSFORM(nickname, SET '${'$'}.name' = name RETURNING CLOB) AS c FROM emp") shouldBe
                "kotlin.String?"
        }

        test("resolves Oracle serialization input nullability exactly") {
            typeOf("SELECT JSON_SERIALIZE(nickname RETURNING CLOB) AS c FROM emp") shouldBe "kotlin.String?"
        }

        test("resolves Oracle pseudocolumn result column types exactly") {
            typeOf("SELECT ROWNUM AS c FROM emp") shouldBe "kotlin.Long"
            typeOf("SELECT LEVEL AS c FROM emp CONNECT BY PRIOR id = dept_id") shouldBe "kotlin.Long"
            typeOf("SELECT ROWID AS c FROM emp") shouldBe "kotlin.String"
            typeOf("SELECT ORA_ROWSCN AS c FROM emp") shouldBe "kotlin.Long"
            typeOf("SELECT OBJECT_VALUE AS c FROM emp") shouldBe "kotlin.String"
            typeOf("SELECT XMLDATA AS c FROM emp") shouldBe "kotlin.String"
        }

        test("resolves Oracle sequence pseudocolumn result column types exactly") {
            typeOf("SELECT emp_seq.NEXTVAL AS c FROM emp") shouldBe "kotlin.Long"
            typeOf("SELECT emp_seq.CURRVAL AS c FROM emp") shouldBe "kotlin.Long"
        }

        test("resolves Oracle flashback versions pseudocolumn result column types exactly") {
            val flashbackClause = "FROM emp VERSIONS BETWEEN SCN MINVALUE AND MAXVALUE"

            typeOf("SELECT VERSIONS_STARTSCN AS c $flashbackClause") shouldBe "kotlin.Long?"
            typeOf("SELECT VERSIONS_ENDSCN AS c $flashbackClause") shouldBe "kotlin.Long?"
            typeOf("SELECT VERSIONS_STARTTIME AS c $flashbackClause") shouldBe "java.time.LocalDateTime?"
            typeOf("SELECT VERSIONS_ENDTIME AS c $flashbackClause") shouldBe "java.time.LocalDateTime?"
            typeOf("SELECT VERSIONS_XID AS c $flashbackClause") shouldBe "kotlin.ByteArray?"
            typeOf("SELECT VERSIONS_OPERATION AS c $flashbackClause") shouldBe "kotlin.String?"
        }

        test("resolves Oracle literal result column types exactly") {
            typeOf("SELECT '' AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT N'' AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT q'[]' AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT nq'[]' AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT CAST(NULL AS NUMBER(10)) AS c FROM emp") shouldBe "kotlin.Long?"
            typeOf("SELECT DATE '2024-01-02' AS c FROM emp") shouldBe "java.time.LocalDateTime"
            typeOf("SELECT TIMESTAMP '2024-01-02 03:04:05' AS c FROM emp") shouldBe "java.time.LocalDateTime"
            typeOf("SELECT TIMESTAMP '2024-01-02 03:04:05' AT TIME ZONE 'UTC' AS c FROM emp") shouldBe "java.time.OffsetDateTime"
            typeOf("SELECT INTERVAL '2' DAY AS c FROM emp") shouldBe "kotlin.String"
            typeOf("SELECT TRUE AS c FROM emp") shouldBe "kotlin.Boolean"
        }

        test("resolves Oracle current datetime result column types exactly") {
            typeOf("SELECT SYSDATE AS c FROM emp") shouldBe "java.time.LocalDateTime"
            typeOf("SELECT CURRENT_DATE AS c FROM emp") shouldBe "java.time.LocalDateTime"
            typeOf("SELECT LOCALTIMESTAMP AS c FROM emp") shouldBe "java.time.LocalDateTime"
            typeOf("SELECT LOCALTIMESTAMP(3) AS c FROM emp") shouldBe "java.time.LocalDateTime"
            typeOf("SELECT SYSTIMESTAMP AS c FROM emp") shouldBe "java.time.OffsetDateTime"
            typeOf("SELECT CURRENT_TIMESTAMP AS c FROM emp") shouldBe "java.time.OffsetDateTime"
            typeOf("SELECT CURRENT_TIMESTAMP(3) AS c FROM emp") shouldBe "java.time.OffsetDateTime"
        }

        test("resolves Oracle AT TIME ZONE result column types exactly") {
            typeOf("SELECT hire_date AT TIME ZONE 'UTC' AS c FROM emp") shouldBe "java.time.OffsetDateTime"
            typeOf("SELECT created_ts AT TIME ZONE 'UTC' AS c FROM emp") shouldBe "java.time.OffsetDateTime?"
            typeOf("SELECT SYSTIMESTAMP AT TIME ZONE 'UTC' AS c FROM emp") shouldBe "java.time.OffsetDateTime"
        }

        test("resolves Oracle current environment result column types exactly") {
            typeOf("SELECT CURRENT_USER AS c FROM emp") shouldBe "kotlin.String"
            typeOf("SELECT CURRENT_SCHEMA AS c FROM emp") shouldBe "kotlin.String"
            typeOf("SELECT SESSION_USER AS c FROM emp") shouldBe "kotlin.String"
            typeOf("SELECT SYS_CONTEXT('USERENV', 'CURRENT_SCHEMA') AS c FROM emp") shouldBe "kotlin.String"
            typeOf("SELECT SYS_CONTEXT('USERENV', 'SESSION_USER') AS c FROM emp") shouldBe "kotlin.String"
        }

        test("resolves Oracle domain function result column types exactly") {
            typeOf("SELECT DOMAIN_DISPLAY(name) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT DOMAIN_ORDER(id) AS c FROM emp") shouldBe "java.math.BigDecimal?"
        }

        test("resolves Oracle collate expression result column types exactly") {
            typeOf("SELECT name COLLATE BINARY_CI AS c FROM emp") shouldBe "kotlin.String"
            typeOf("SELECT nickname COLLATE BINARY_CI AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT 'smith' COLLATE BINARY_CI AS c FROM emp") shouldBe "kotlin.String"
        }

        test("resolves Oracle numeric operator result column types exactly") {
            typeOf("SELECT id + 1 AS c FROM emp") shouldBe "kotlin.Long"
            typeOf("SELECT salary + 1 AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT salary * 2 AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT id / 2 AS c FROM emp") shouldBe "java.math.BigDecimal"
            typeOf("SELECT bonus + salary AS c FROM emp") shouldBe "kotlin.Double?"
        }

        test("resolves Oracle datetime arithmetic result column types exactly") {
            typeOf("SELECT hire_date + 1 AS c FROM emp") shouldBe "java.time.LocalDateTime"
            typeOf("SELECT hire_date - 7 AS c FROM emp") shouldBe "java.time.LocalDateTime"
            typeOf("SELECT 1 + hire_date AS c FROM emp") shouldBe "java.time.LocalDateTime"
            typeOf("SELECT created_ts + 30 AS c FROM emp") shouldBe "java.time.LocalDateTime?"
            typeOf("SELECT hire_date - hire_date AS c FROM emp") shouldBe "java.math.BigDecimal"
            typeOf("SELECT hire_date - created_ts AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT created_ts - created_ts AS c FROM emp") shouldBe "kotlin.String?"
        }

        test("resolves Oracle datetime ceil and floor result column types exactly") {
            typeOf("SELECT CEIL(hire_date) AS c FROM emp") shouldBe "java.time.LocalDateTime"
            typeOf("SELECT FLOOR(created_ts) AS c FROM emp") shouldBe "java.time.LocalDateTime?"
        }

        test("resolves Oracle datetime interval arithmetic result column types exactly") {
            typeOf("SELECT hire_date + INTERVAL '1' DAY AS c FROM emp") shouldBe "java.time.LocalDateTime"
            typeOf("SELECT hire_date - INTERVAL '2' HOUR AS c FROM emp") shouldBe "java.time.LocalDateTime"
            typeOf("SELECT created_ts + INTERVAL '1' DAY AS c FROM emp") shouldBe "java.time.LocalDateTime?"
            typeOf("SELECT hire_date + NUMTODSINTERVAL(1, 'DAY') AS c FROM emp") shouldBe "java.time.LocalDateTime"
            typeOf("SELECT INTERVAL '1' DAY + hire_date AS c FROM emp") shouldBe "java.time.LocalDateTime"
        }

        test("propagates Oracle interval conversion nullability exactly") {
            typeOf("SELECT NUMTODSINTERVAL(dept_id, 'DAY') AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT NUMTOYMINTERVAL(dept_id, 'MONTH') AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT TO_DSINTERVAL(nickname) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT TO_YMINTERVAL(nickname) AS c FROM emp") shouldBe "kotlin.String?"
        }

        test("propagates Oracle system conversion nullability exactly") {
            typeOf("SELECT SCN_TO_TIMESTAMP(dept_id) AS c FROM emp") shouldBe "java.time.LocalDateTime?"
            typeOf("SELECT TIMESTAMP_TO_SCN(created_ts) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT ORA_DST_AFFECTED(created_ts) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT ORA_DST_ERROR(created_ts) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT ORA_DST_CONVERT(created_ts) AS c FROM emp") shouldBe "java.time.OffsetDateTime?"
            typeOf("SELECT TZ_OFFSET(nickname) AS c FROM emp") shouldBe "kotlin.String?"
        }

        test("resolves Oracle 26ai conversion result types and nullability exactly") {
            typeOf("SELECT TO_BOOLEAN('TRUE') AS c FROM emp") shouldBe "kotlin.Boolean"
            typeOf("SELECT TO_BOOLEAN(name) AS c FROM emp") shouldBe "kotlin.Boolean"
            typeOf("SELECT TO_BOOLEAN(nickname) AS c FROM emp") shouldBe "kotlin.Boolean?"
            typeOf("SELECT TO_BOOLEAN(CAST(NULL AS VARCHAR2(5))) AS c FROM emp") shouldBe "kotlin.Boolean?"
            typeOf("SELECT TO_UTC_TIMESTAMP_TZ('2024-01-01') AS c FROM emp") shouldBe "java.time.OffsetDateTime"
            typeOf("SELECT TO_UTC_TIMESTAMP_TZ(name) AS c FROM emp") shouldBe "java.time.OffsetDateTime"
            typeOf("SELECT TO_UTC_TIMESTAMP_TZ(nickname) AS c FROM emp") shouldBe "java.time.OffsetDateTime?"
            typeOf("SELECT TO_UTC_TIMESTAMP_TZ(CAST(NULL AS VARCHAR2(20))) AS c FROM emp") shouldBe
                "java.time.OffsetDateTime?"
        }

        test("propagates Oracle calendar function nullability exactly") {
            typeOf("SELECT CALENDAR_YEAR(created_ts) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT FISCAL_YEAR(created_ts, fiscal_start) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT RETAIL_YEAR(created_ts, fmt, restated) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT CALENDAR_YEAR_START_DATE(created_ts) AS c FROM emp") shouldBe "java.time.LocalDateTime?"
            typeOf("SELECT FISCAL_YEAR_START_DATE(created_ts, fiscal_start) AS c FROM emp") shouldBe "java.time.LocalDateTime?"
            typeOf("SELECT RETAIL_YEAR_START_DATE(created_ts, restated) AS c FROM emp") shouldBe "java.time.LocalDateTime?"
            typeOf("SELECT CALENDAR_YEAR_NUMBER(created_ts) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT FISCAL_YEAR_NUMBER(created_ts, fiscal_start) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT RETAIL_YEAR_NUMBER(created_ts, restated) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT CALENDAR_ADD_DAYS(created_ts, periods) AS c FROM emp") shouldBe "java.time.LocalDateTime?"
            typeOf("SELECT FISCAL_ADD_DAYS(created_ts, periods, fiscal_start) AS c FROM emp") shouldBe "java.time.LocalDateTime?"
            typeOf("SELECT RETAIL_ADD_DAYS(created_ts, periods, restated) AS c FROM emp") shouldBe "java.time.LocalDateTime?"
            typeOf("SELECT RETAIL_DAY_EXISTS(created_ts, restated) AS c FROM emp") shouldBe "kotlin.Boolean?"
        }

        test("propagates Oracle vector function nullability exactly") {
            typeOf("SELECT TO_VECTOR(nickname) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT FROM_VECTOR(embedding) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT VECTOR_DISTANCE(embedding, target_embedding) AS c FROM emp") shouldBe "kotlin.Double?"
            typeOf("SELECT L2_DISTANCE(embedding, target_embedding) AS c FROM emp") shouldBe "kotlin.Double?"
            typeOf("SELECT VECTOR_DIMS(embedding) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT VECTOR_DIMENSION_COUNT(embedding) AS c FROM emp") shouldBe "kotlin.Long?"
            typeOf("SELECT VECTOR_DIMENSION_FORMAT(embedding) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT VECTOR_SERIALIZE(embedding RETURNING CLOB FORMAT DENSE) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT VECTOR_EMBEDDING(all_minilm_l12 USING nickname AS DATA) AS c FROM emp") shouldBe "kotlin.String?"
        }

        test("propagates Oracle vector distance shorthand nullability exactly") {
            typeOf("SELECT target_embedding <-> target_embedding AS c FROM emp") shouldBe "kotlin.Double"
            typeOf("SELECT target_embedding <=> target_embedding AS c FROM emp") shouldBe "kotlin.Double"
            typeOf("SELECT target_embedding <#> target_embedding AS c FROM emp") shouldBe "kotlin.Double"
            typeOf("SELECT embedding <-> target_embedding AS c FROM emp") shouldBe "kotlin.Double?"
            typeOf("SELECT target_embedding <=> embedding AS c FROM emp") shouldBe "kotlin.Double?"
            typeOf("SELECT embedding <#> embedding AS c FROM emp") shouldBe "kotlin.Double?"
        }

        test("resolves Oracle grouping function result column types exactly") {
            typeOf("SELECT GROUPING(dept_id) AS c FROM emp GROUP BY ROLLUP(dept_id)") shouldBe "kotlin.Long"
            typeOf("SELECT GROUPING_ID(dept_id) AS c FROM emp GROUP BY ROLLUP(dept_id)") shouldBe "kotlin.Long"
            typeOf("SELECT GROUP_ID() AS c FROM emp GROUP BY dept_id") shouldBe "kotlin.Long"
        }

        test("resolves Oracle concatenation operator result column types exactly") {
            typeOf("SELECT id || name AS c FROM emp") shouldBe "kotlin.String"
            typeOf("SELECT salary || name AS c FROM emp") shouldBe "kotlin.String"
            typeOf("SELECT CONCAT(nickname, nickname) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT CONCAT(nickname, name) AS c FROM emp") shouldBe "kotlin.String"
        }

        test("resolves Oracle analytic function result column types exactly") {
            typeOf("SELECT ROW_NUMBER() OVER (ORDER BY id) AS c FROM emp") shouldBe "kotlin.Long"
            typeOf("SELECT LAG(salary) OVER (ORDER BY id) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT FIRST_VALUE(name) OVER (ORDER BY id) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT SUM(salary) OVER (PARTITION BY dept_id) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT CUME_DIST() OVER (ORDER BY salary) AS c FROM emp") shouldBe "java.math.BigDecimal"
            typeOf("SELECT PERCENT_RANK() OVER (ORDER BY salary) AS c FROM emp") shouldBe "java.math.BigDecimal"
            typeOf("SELECT RATIO_TO_REPORT(salary) OVER () AS c FROM emp") shouldBe "kotlin.Double?"
        }

        test("resolves Oracle linear regression aggregate result column types exactly") {
            typeOf("SELECT REGR_COUNT(salary, bonus) AS c FROM emp") shouldBe "kotlin.Long"
            typeOf("SELECT REGR_SLOPE(salary, bonus) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT REGR_INTERCEPT(salary, bonus) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT REGR_R2(salary, bonus) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT REGR_AVGX(salary, bonus) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT REGR_AVGY(salary, bonus) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT REGR_SXX(salary, bonus) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT REGR_SYY(salary, bonus) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT REGR_SXY(salary, bonus) AS c FROM emp") shouldBe "java.math.BigDecimal?"
        }

        test("resolves Oracle statistical test aggregate result types exactly") {
            typeOf("SELECT STATS_BINOMIAL_TEST(id, 1, 0.5) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT STATS_BINOMIAL_TEST(id, 1, 0.5, 'TWO_SIDED_PROB') AS c FROM emp") shouldBe
                "java.math.BigDecimal?"
            typeOf("SELECT STATS_CROSSTAB(nickname, id) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT STATS_CROSSTAB(nickname, id, 'CHISQ_OBS') AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT STATS_F_TEST(id, salary) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT STATS_KS_TEST(id, salary) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT STATS_MW_TEST(id, salary) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT STATS_ONE_WAY_ANOVA(id, salary) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT STATS_T_TEST_ONE(salary, 0) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT STATS_T_TEST_PAIRED(salary, bonus) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT STATS_T_TEST_INDEP(id, salary) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT STATS_T_TEST_INDEPU(id, salary) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT STATS_WSR_TEST(salary, bonus) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT STATS_MODE(nickname) AS c FROM emp") shouldBe "kotlin.String?"
        }

        test("resolves Oracle value aggregate result column types exactly") {
            typeOf("SELECT ANY_VALUE(name) AS c FROM emp") shouldBe "kotlin.String?"
            typeOf("SELECT ANY_VALUE(salary) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT ANY_VALUE(CAST(1 AS NUMBER)) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT ANY_VALUE(CAST(? AS NUMBER)) AS c FROM emp") shouldBe "java.math.BigDecimal?"
            typeOf("SELECT ANY_VALUE(CAST(:amount_bind AS NUMBER(10, 2))) AS c FROM emp") shouldBe
                "java.math.BigDecimal?"
            typeOf("SELECT ANY_VALUE(id + 1) AS c FROM emp") shouldBe "kotlin.Long?"
            typeOf("SELECT STATS_MODE(id) AS c FROM emp") shouldBe "kotlin.Long?"
            typeOf("SELECT STATS_MODE(nickname) AS c FROM emp") shouldBe "kotlin.String?"
        }
    })

private fun oracleResultColumnTypes(
    sql: String,
    fileName: String = "Test.sq",
): List<String> {
    val root = Files.createTempDirectory("sqldelight-oracle-result-column-type-test").toFile()
    val sourceDirectory = File(root, "com/example").apply { mkdirs() }
    File(sourceDirectory, fileName).writeText(sql)

    val errors = mutableListOf<String>()
    val compilationUnit = OracleResultColumnTypeCompilationUnit(File(root, "output"))
    val environment =
        SqlDelightEnvironment(
            sourceFolders = listOf(root),
            dependencyFolders = emptyList(),
            properties =
                OracleResultColumnTypeDatabaseProperties(
                    rootDirectory = root,
                    compilationUnit = compilationUnit,
                ),
            dialect = OracleDialect(),
            verifyMigrations = true,
            moduleName = "oracle-result-column-type-test",
            compilationUnit = compilationUnit,
        )

    LanguageParserDefinitions.INSTANCE.forLanguage(SqlDelightLanguage).createParser(environment.project)
    LanguageParserDefinitions.INSTANCE.forLanguage(MigrationLanguage).createParser(environment.project)
    environment.annotate(listOf(OptimisticLockCompilerAnnotator())) { element, message ->
        val documentManager = PsiDocumentManager.getInstance(element.project)
        val document = requireNotNull(documentManager.getDocument(element.containingFile))
        val lineNumber = document.getLineNumber(element.textOffset)
        errors += "${element.containingFile.name}: (${lineNumber + 1}): $message"
    }
    check(errors.isEmpty()) { "Unexpected annotation errors: $errors" }

    val resultTypes = mutableListOf<String>()
    environment.forSourceFiles { psiFile ->
        if (psiFile is SqlDelightQueriesFile) {
            psiFile.namedQueries.forEach { query ->
                query.resultColumns.forEach { type ->
                    resultTypes += type.javaType.toString()
                }
            }
        }
    }
    return resultTypes
}

private data class OracleResultColumnTypeCompilationUnit(
    override val outputDirectoryFile: File,
) : SqlDelightCompilationUnit {
    override val name: String = "test"
    override val sourceFolders: Set<SqlDelightSourceFolder> = emptySet()
}

private data class OracleResultColumnTypeDatabaseProperties(
    override val rootDirectory: File,
    private val compilationUnit: SqlDelightCompilationUnit,
) : SqlDelightDatabaseProperties {
    override val packageName: String = "com.example"
    override val className: String = "TestDatabase"
    override val dependencies: List<SqlDelightDatabaseName> = emptyList()
    override val compilationUnits: List<SqlDelightCompilationUnit> = listOf(compilationUnit)
    override val deriveSchemaFromMigrations: Boolean = false
    override val generateAsync: Boolean = false
    override val expandSelectStar: Boolean = true
    override val codegenExcludedColumns: Set<String> = emptySet()
    override val treatNullAsUnknownForEquality: Boolean = false
}
