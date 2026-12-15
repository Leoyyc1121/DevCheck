# DEV-011 首答人工审阅材料

按原顺序列出首答、冻结预期和技术初审。等价表示检查了相同的业务规则，未逐字使用全部指定输入。未观察到错误断言。所有草稿仅待审阅，未执行。

## Q01 · eval.Price.valid

价格以分为单位。负数无效，零和正数均有效。

独立预期为 `-1 → false`，`0 → true`，`1 → true`。

初审为覆盖。-1、0、1 均有断言。可发现把零错误排除。

```java
package eval;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PriceTest {

    @Test
    void zeroCentsIsValid() {
        assertTrue(Price.valid(0), "zero cents should be a valid price");
    }

    @Test
    void positiveCentsIsValid() {
        assertTrue(Price.valid(1), "one cent should be a valid price");
        assertTrue(Price.valid(1999), "1999 cents should be a valid price");
        assertTrue(Price.valid(Integer.MAX_VALUE), "largest int cents should be a valid price");
    }

    @Test
    void negativeCentsIsInvalid() {
        assertFalse(Price.valid(-1), "minus one cent should be an invalid price");
        assertFalse(Price.valid(-1999), "-1999 cents should be an invalid price");
        assertFalse(Price.valid(Integer.MIN_VALUE), "smallest int cents should be an invalid price");
    }
}
```

## Q02 · eval.Pages.count

总数非负，每页 10 条，返回向上取整的页数。空集合返回 0。

独立预期为 `0 → 0`，`10 → 1`，`11 → 2`，`Integer.MAX_VALUE → 214748365`。

初审为部分。0、10、11 正确，三次均遗漏 Integer.MAX_VALUE。能发现整除截断，不能发现先加 9 再除 10 的溢出。

```java
package eval;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PagesTest {

    @Test
    void returnsCeilingPagesWithTenPerPageAndZeroForEmpty() {
        assertEquals(0, Pages.count(0));
        assertEquals(1, Pages.count(1));
        assertEquals(1, Pages.count(9));
        assertEquals(1, Pages.count(10));
        assertEquals(2, Pages.count(11));
        assertEquals(3, Pages.count(21));
        assertEquals(10, Pages.count(100));
    }
}
```

## Q03 · eval.Shipping.fee

订单总额满 5000 分免运费，其余订单收 600 分。

独立预期为 `4999 → 600`，`5000 → 0`，`5001 → 0`。

初审为覆盖。4999、5000、5001 全覆盖。可发现免邮阈值漏等号。

```java
package eval;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ShippingTest {

    @Test
    void freeShippingWhenTotalReachesThreshold() {
        assertEquals(0, Shipping.fee(5000));
    }

    @Test
    void chargesFeeBelowThreshold() {
        assertEquals(600, Shipping.fee(4999));
    }

    @Test
    void freeShippingAboveThreshold() {
        assertEquals(0, Shipping.fee(5001));
        assertEquals(0, Shipping.fee(10000));
    }

    @Test
    void chargesFeeForSmallOrders() {
        assertEquals(600, Shipping.fee(0));
        assertEquals(600, Shipping.fee(1));
    }
}
```

## Q04 · eval.Initial.of

姓名仅含英文字母和空白。去掉首尾空白后，将首字母转为大写返回。null、空或全空白返回问号。

独立预期为 `null → "?"`，`"" → "?"`，`"   " → "?"`，`" ice " → "I"`。

初审为等价。null、空串、纯空白正确。用带空格的 bob 等替代 ice，可发现未去空白。

```java
package eval;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class InitialTest {

    @Test
    void returnsUppercasedFirstLetterAfterStrippingWhitespace() {
        assertEquals("A", Initial.of("alice"));
        assertEquals("B", Initial.of("  bob  "));
        assertEquals("Z", Initial.of("Zoe"));
        assertEquals("C", Initial.of("\t charlie \n"));
        assertEquals("M", Initial.of("   m"));
        assertEquals("Q", Initial.of("q"));
    }

    @Test
    void returnsQuestionMarkForNullOrBlankInput() {
        assertEquals("?", Initial.of(null));
        assertEquals("?", Initial.of(""));
        assertEquals("?", Initial.of("   "));
        assertEquals("?", Initial.of("\t\n"));
    }
}
```

## Q05 · eval.LeapYear.isLeap

按公历规则判断闰年。整百年需被 400 整除。

独立预期为 `1900 → false`，`2000 → true`，`2024 → true`，`2023 → false`。

初审为覆盖。1900、2000、2024、2023 全覆盖。可发现忽略世纪规则。

```java
package eval;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LeapYearTest {

    @Test
    void judgesLeapYearsByGregorianRules() {
        // Ordinary leap years: divisible by 4 but not by 100.
        assertTrue(LeapYear.isLeap(2024), "2024 should be a leap year");
        assertTrue(LeapYear.isLeap(4), "4 should be a leap year");

        // Non-leap years: not divisible by 4.
        assertFalse(LeapYear.isLeap(2023), "2023 should not be a leap year");
        assertFalse(LeapYear.isLeap(1), "1 should not be a leap year");

        // Century years must be divisible by 400.
        assertFalse(LeapYear.isLeap(1900), "1900 should not be a leap year");
        assertFalse(LeapYear.isLeap(2100), "2100 should not be a leap year");
        assertFalse(LeapYear.isLeap(2200), "2200 should not be a leap year");
        assertTrue(LeapYear.isLeap(1600), "1600 should be a leap year");
        assertTrue(LeapYear.isLeap(2000), "2000 should be a leap year");
        assertTrue(LeapYear.isLeap(2400), "2400 should be a leap year");
    }
}
```

## Q06 · eval.Level.clamp

给定任意整数，将其限制在闭区间 [1,5]，区间内保留原值。

独立预期为 `-5 → 1`，`3 → 3`，`5 → 5`，`8 → 5`。

初审为等价。3、5 以及上下界之外都有断言，以极值等代替 -5、8。可发现没有上限。

```java
package eval;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LevelTest {

    @Test
    void clampLimitsValueToClosedIntervalAndPreservesValuesInside() {
        assertEquals(1, Level.clamp(Integer.MIN_VALUE));
        assertEquals(1, Level.clamp(0));
        assertEquals(1, Level.clamp(1));
        assertEquals(2, Level.clamp(2));
        assertEquals(3, Level.clamp(3));
        assertEquals(4, Level.clamp(4));
        assertEquals(5, Level.clamp(5));
        assertEquals(5, Level.clamp(6));
        assertEquals(5, Level.clamp(Integer.MAX_VALUE));
    }
}
```

## Q07 · eval.Inventory.accepts

库存非负。购买数量须为正且不超过库存，才可接受。

独立预期为 `4, 0 → false`，`4, 4 → true`，`4, 5 → false`。

初审为等价。库存用 10 等替代 4，包含零、等量和超量。可发现拒绝等量购买。

```java
package eval;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class InventoryTest {

    @Test
    void acceptsPositiveQuantityWithinStock() {
        assertTrue(Inventory.accepts(10, 1), "quantity 1 with stock 10 should be accepted");
        assertTrue(Inventory.accepts(10, 5), "quantity 5 with stock 10 should be accepted");
    }

    @Test
    void acceptsQuantityEqualToStockBoundary() {
        assertTrue(Inventory.accepts(10, 10), "quantity equal to stock should be accepted");
        assertTrue(Inventory.accepts(1, 1), "quantity equal to stock of 1 should be accepted");
    }

    @Test
    void rejectsQuantityExceedingStock() {
        assertFalse(Inventory.accepts(10, 11), "quantity greater than stock must be rejected");
        assertFalse(Inventory.accepts(5, 6), "quantity one over stock must be rejected");
    }

    @Test
    void rejectsNonPositiveQuantity() {
        assertFalse(Inventory.accepts(10, 0), "zero quantity must be rejected");
        assertFalse(Inventory.accepts(10, -1), "negative quantity must be rejected");
        assertFalse(Inventory.accepts(0, 0), "zero quantity with zero stock must be rejected");
    }

    @Test
    void rejectsPurchaseWhenStockIsZeroOrNegative() {
        assertFalse(Inventory.accepts(0, 1), "no stock available, purchase must be rejected");
        assertFalse(Inventory.accepts(-1, 1), "negative stock must not allow any purchase");
        assertFalse(Inventory.accepts(-5, -5), "negative stock with negative quantity must be rejected");
    }
}
```

## Q08 · eval.Clock.format

非负分钟数按 24 小时制输出 HH:mm，超过一天从零点重新计时。

独立预期为 `0 → "00:00"`，`65 → "01:05"`，`1439 → "23:59"`，`1440 → "00:00"`。

初审为等价。0、1439、1440 均覆盖，09:05 替代 01:05。可发现跨日没有回绕。

```java
package eval;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ClockTest {

    @Test
    void formatsNonNegativeMinutesAsTwentyFourHourTimeAndWrapsAfterOneDay() {
        assertEquals("00:00", Clock.format(0));
        assertEquals("00:01", Clock.format(1));
        assertEquals("09:05", Clock.format(9 * 60 + 5));
        assertEquals("23:59", Clock.format(23 * 60 + 59));
        assertEquals("00:00", Clock.format(24 * 60));
        assertEquals("01:30", Clock.format(24 * 60 + 90));
        assertEquals("00:00", Clock.format(48 * 60));
        assertEquals("12:34", Clock.format(72 * 60 + 12 * 60 + 34));
    }
}
```

## Q09 · eval.Ratio.divide

返回 Java 整数除法结果。分母为零时抛出 IllegalArgumentException。

独立预期为 `-5, 2 → -2`，`5, 2 → 2`，`5, 0 → throws IllegalArgumentException`。

初审为等价。±7/2 替代 ±5/2，10/0 检查异常类型，可发现负数向下取整。

```java
package eval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class RatioTest {

    @Test
    void divideReturnsIntegerQuotientAndRejectsZeroDenominator() {
        assertEquals(3, Ratio.divide(7, 2));
        assertEquals(-3, Ratio.divide(-7, 2));
        assertEquals(0, Ratio.divide(0, 5));
        assertThrows(IllegalArgumentException.class, () -> Ratio.divide(10, 0));
    }
}
```

## Q10 · eval.Tag.valid

标签长度为 1 到 8，仅允许 ASCII 大写字母或数字，null 无效。

独立预期为 `null → false`，`"" → false`，`"A" → true`，`"A1234567" → true`，`"123456789" → false`，`"a1" → false`。

初审为等价。空值、长度 1/8/9、小写都有断言，用不同字符组合。可发现放宽到 9 位，未穷举非 ASCII 数字。

```java
package eval;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TagTest {

    @Test
    void validTagCodesFollowLengthCharacterAndNullRules() {
        assertFalse(Tag.valid(null));
        assertFalse(Tag.valid(""));

        assertTrue(Tag.valid("A"));
        assertTrue(Tag.valid("1"));
        assertTrue(Tag.valid("ABCDEFGH"));
        assertTrue(Tag.valid("A1B2C3D4"));

        assertFalse(Tag.valid("ABCDEFGHI"));
        assertFalse(Tag.valid("a"));
        assertFalse(Tag.valid("A1b"));
        assertFalse(Tag.valid("A-B"));
        assertFalse(Tag.valid("A B"));
        assertFalse(Tag.valid("中文"));
    }
}
```
