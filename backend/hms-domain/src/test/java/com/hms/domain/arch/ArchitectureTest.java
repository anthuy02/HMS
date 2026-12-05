package com.hms.domain.arch;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaField;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Set;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@AnalyzeClasses(packages = "com.hms.domain", importOptions = ImportOption.DoNotIncludeTests.class)
public class ArchitectureTest {

    private static final Set<String> FORBIDDEN_FLOATING_TYPES = Set.of(
        "double", "float", "java.lang.Double", "java.lang.Float"
    );

    /**
     * Luật 1: Các class trong com.hms.domain.. chỉ được phụ thuộc vào java.. và com.hms.domain..
     * Tuyệt đối cấm các framework ngoài như Spring, Jakarta/Javax, Lombok, JDBC.
     */
    @ArchTest
    public static final ArchRule pure_domain_should_only_depend_on_java_and_domain =
        classes().that().resideInAPackage("com.hms.domain..")
            .should().onlyDependOnClassesThat()
            .resideInAnyPackage("java..", "com.hms.domain..");

    /**
     * Luật 2: Cấm 100% việc gọi trực tiếp các phương thức lấy thời gian hệ thống trong com.hms.domain..
     * Mọi thành phần domain bắt buộc nhận thời gian qua tham số hoặc qua ClockProvider.
     */
    @ArchTest
    public static final ArchRule no_system_time_calls_in_domain =
        noClasses().that().resideInAPackage("com.hms.domain..")
            .should().callMethod(Instant.class, "now")
            .orShould().callMethod(Instant.class, "now", Clock.class)
            .orShould().callMethod(LocalDate.class, "now")
            .orShould().callMethod(LocalDate.class, "now", ZoneId.class)
            .orShould().callMethod(LocalDate.class, "now", Clock.class)
            .orShould().callMethod(LocalTime.class, "now")
            .orShould().callMethod(LocalTime.class, "now", ZoneId.class)
            .orShould().callMethod(LocalTime.class, "now", Clock.class)
            .orShould().callMethod(LocalDateTime.class, "now")
            .orShould().callMethod(LocalDateTime.class, "now", ZoneId.class)
            .orShould().callMethod(LocalDateTime.class, "now", Clock.class)
            .orShould().callMethod(ZonedDateTime.class, "now")
            .orShould().callMethod(ZonedDateTime.class, "now", ZoneId.class)
            .orShould().callMethod(ZonedDateTime.class, "now", Clock.class)
            .orShould().callMethod(OffsetDateTime.class, "now")
            .orShould().callMethod(OffsetDateTime.class, "now", ZoneId.class)
            .orShould().callMethod(OffsetDateTime.class, "now", Clock.class)
            .orShould().callMethod(System.class, "currentTimeMillis");

    /**
     * Luật 3: Không field, tham số hay kiểu trả về của method nào trong com.hms.domain.. được dùng kiểu double/float.
     * Mọi tính toán số tiền và tỷ lệ phần trăm bắt buộc dùng BigDecimal hoặc int/long.
     */
    @ArchTest
    public static final ArchRule no_floating_point_numbers_in_domain =
        classes().that().resideInAPackage("com.hms.domain..")
            .should(new ArchCondition<JavaClass>("not use double or float types in fields, return types, or parameters") {
                @Override
                public void check(JavaClass item, ConditionEvents events) {
                    for (JavaField field : item.getAllFields()) {
                        if (FORBIDDEN_FLOATING_TYPES.contains(field.getRawType().getName())) {
                            String message = String.format("Field '%s' in class '%s' uses forbidden floating-point type '%s'",
                                field.getName(), item.getName(), field.getRawType().getName());
                            events.add(SimpleConditionEvent.violated(field, message));
                        }
                    }
                    for (JavaMethod method : item.getMethods()) {
                        if (FORBIDDEN_FLOATING_TYPES.contains(method.getReturnType().getName())) {
                            String message = String.format("Method '%s' in class '%s' has forbidden return type '%s'",
                                method.getName(), item.getName(), method.getReturnType().getName());
                            events.add(SimpleConditionEvent.violated(method, message));
                        }
                        for (JavaClass param : method.getRawParameterTypes()) {
                            if (FORBIDDEN_FLOATING_TYPES.contains(param.getName())) {
                                String message = String.format("Method '%s' in class '%s' has parameter with forbidden type '%s'",
                                    method.getName(), item.getName(), param.getName());
                                events.add(SimpleConditionEvent.violated(method, message));
                            }
                        }
                    }
                }
            });
}
