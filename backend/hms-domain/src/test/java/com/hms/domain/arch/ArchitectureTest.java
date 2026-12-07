package com.hms.domain.arch;

import com.hms.domain.model.Reservation;
import com.hms.domain.service.CancellationPolicy;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaConstructor;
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
import java.time.MonthDay;
import java.time.OffsetDateTime;
import java.time.OffsetTime;
import java.time.Year;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Set;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

@AnalyzeClasses(
    packages = {"com.hms.domain", "com.hms.application"},
    importOptions = ImportOption.DoNotIncludeTests.class
)
public class ArchitectureTest {

    private static final Set<String> FORBIDDEN_FLOATING_TYPES = Set.of(
        "double", "float", "java.lang.Double", "java.lang.Float"
    );

    /**
     * Luật 1: Các class trong com.hms.domain.. chỉ được phụ thuộc vào java.. và com.hms.domain..
     * Tuyệt đối cấm các framework ngoài như Spring, Jakarta/Javax, Lombok, JUnit, ArchUnit.
     */
    @ArchTest
    public static final ArchRule pure_domain_should_only_depend_on_java_and_domain =
        classes().that().resideInAPackage("com.hms.domain..")
            .should().onlyDependOnClassesThat()
            .resideInAnyPackage("java..", "com.hms.domain..");

    /**
     * Luật 1b (P1-F13a): Cấm tường minh java.sql.., javax.., jakarta.. trong com.hms.domain..
     */
    @ArchTest
    public static final ArchRule no_forbidden_jdk_or_ee_packages_in_domain =
        noClasses().that().resideInAPackage("com.hms.domain..")
            .should().dependOnClassesThat()
            .resideInAnyPackage("java.sql..", "javax..", "jakarta..");

    /**
     * Luật 2 (P1-F13b): Cấm 100% việc gọi trực tiếp các phương thức lấy thời gian hệ thống trong com.hms.domain..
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
            .orShould().callMethod(MonthDay.class, "now")
            .orShould().callMethod(MonthDay.class, "now", ZoneId.class)
            .orShould().callMethod(MonthDay.class, "now", Clock.class)
            .orShould().callMethod(Year.class, "now")
            .orShould().callMethod(Year.class, "now", ZoneId.class)
            .orShould().callMethod(Year.class, "now", Clock.class)
            .orShould().callMethod(YearMonth.class, "now")
            .orShould().callMethod(YearMonth.class, "now", ZoneId.class)
            .orShould().callMethod(YearMonth.class, "now", Clock.class)
            .orShould().callMethod(OffsetTime.class, "now")
            .orShould().callMethod(OffsetTime.class, "now", ZoneId.class)
            .orShould().callMethod(OffsetTime.class, "now", Clock.class)
            .orShould().callMethod(Clock.class, "systemUTC")
            .orShould().callMethod(Clock.class, "systemDefaultZone")
            .orShould().callMethod(Clock.class, "system", ZoneId.class)
            .orShould().callMethod(System.class, "currentTimeMillis")
            .orShould().callMethod(System.class, "nanoTime");

    /**
     * Luật 3 (P1-F13c): Không field, tham số constructor/method hay kiểu trả về nào trong com.hms.domain.. được dùng double/float.
     * Mọi tính toán số tiền và tỷ lệ phần trăm bắt buộc dùng BigDecimal hoặc int/long.
     */
    @ArchTest
    public static final ArchRule no_floating_point_numbers_in_domain =
        classes().that().resideInAPackage("com.hms.domain..")
            .should(new ArchCondition<JavaClass>("not use double or float types in fields, constructors, return types, or parameters") {
                @Override
                public void check(JavaClass item, ConditionEvents events) {
                    for (JavaField field : item.getAllFields()) {
                        if (FORBIDDEN_FLOATING_TYPES.contains(field.getRawType().getName())) {
                            String message = String.format("Field '%s' in class '%s' uses forbidden floating-point type '%s'",
                                field.getName(), item.getName(), field.getRawType().getName());
                            events.add(SimpleConditionEvent.violated(field, message));
                        }
                    }
                    for (JavaConstructor constructor : item.getConstructors()) {
                        for (JavaClass param : constructor.getRawParameterTypes()) {
                            if (FORBIDDEN_FLOATING_TYPES.contains(param.getName())) {
                                String message = String.format("Constructor '%s' in class '%s' has parameter with forbidden type '%s'",
                                    constructor.getFullName(), item.getName(), param.getName());
                                events.add(SimpleConditionEvent.violated(constructor, message));
                            }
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

    /**
     * Luật 4 (OPEN-20, Q2): Cấm mọi vòng phụ thuộc giữa các package trong com.hms.domain.(*)..,
     * ngoại trừ duy nhất cạnh Reservation -> CancellationPolicy đã chốt ở OPEN-20.
     */
    @ArchTest
    public static final ArchRule no_unexpected_package_cycles_in_domain =
        slices().matching("com.hms.domain.(*)..")
            .should().beFreeOfCycles()
            .ignoreDependency(Reservation.class, CancellationPolicy.class);

    /**
     * Luật 6 (P7 §6.1): Các class trong com.hms.application.. chỉ được phụ thuộc vào java.., com.hms.domain.. và com.hms.application..
     */
    @ArchTest
    public static final ArchRule application_should_only_depend_on_java_domain_and_application =
        classes().that().resideInAPackage("com.hms.application..")
            .should().onlyDependOnClassesThat()
            .resideInAnyPackage("java..", "com.hms.domain..", "com.hms.application..");

    /**
     * Luật 7 (P7 §6.1): Cấm tường minh java.sql.., javax.., jakarta.. trong com.hms.application..
     */
    @ArchTest
    public static final ArchRule no_forbidden_jdk_or_ee_packages_in_application =
        noClasses().that().resideInAPackage("com.hms.application..")
            .should().dependOnClassesThat()
            .resideInAnyPackage("java.sql..", "javax..", "jakarta..");

    /**
     * Luật 8 (P7 §6.1): Cấm gọi trực tiếp đồng hồ hệ thống trong com.hms.application..
     */
    @ArchTest
    public static final ArchRule no_system_time_calls_in_application =
        noClasses().that().resideInAPackage("com.hms.application..")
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
            .orShould().callMethod(MonthDay.class, "now")
            .orShould().callMethod(MonthDay.class, "now", ZoneId.class)
            .orShould().callMethod(MonthDay.class, "now", Clock.class)
            .orShould().callMethod(Year.class, "now")
            .orShould().callMethod(Year.class, "now", ZoneId.class)
            .orShould().callMethod(Year.class, "now", Clock.class)
            .orShould().callMethod(YearMonth.class, "now")
            .orShould().callMethod(YearMonth.class, "now", ZoneId.class)
            .orShould().callMethod(YearMonth.class, "now", Clock.class)
            .orShould().callMethod(OffsetTime.class, "now")
            .orShould().callMethod(OffsetTime.class, "now", ZoneId.class)
            .orShould().callMethod(OffsetTime.class, "now", Clock.class)
            .orShould().callMethod(Clock.class, "systemUTC")
            .orShould().callMethod(Clock.class, "systemDefaultZone")
            .orShould().callMethod(Clock.class, "system", ZoneId.class)
            .orShould().callMethod(System.class, "currentTimeMillis")
            .orShould().callMethod(System.class, "nanoTime");

    /**
     * Luật 9 (P7 §6.1): Cấm dùng double/float trong com.hms.application..
     */
    @ArchTest
    public static final ArchRule no_floating_point_numbers_in_application =
        classes().that().resideInAPackage("com.hms.application..")
            .should(new ArchCondition<JavaClass>("not use double or float types in fields, constructors, return types, or parameters") {
                @Override
                public void check(JavaClass item, ConditionEvents events) {
                    for (JavaField field : item.getAllFields()) {
                        if (FORBIDDEN_FLOATING_TYPES.contains(field.getRawType().getName())) {
                            String message = String.format("Field '%s' in class '%s' uses forbidden floating-point type '%s'",
                                field.getName(), item.getName(), field.getRawType().getName());
                            events.add(SimpleConditionEvent.violated(field, message));
                        }
                    }
                    for (JavaConstructor constructor : item.getConstructors()) {
                        for (JavaClass param : constructor.getRawParameterTypes()) {
                            if (FORBIDDEN_FLOATING_TYPES.contains(param.getName())) {
                                String message = String.format("Constructor '%s' in class '%s' has parameter with forbidden type '%s'",
                                    constructor.getFullName(), item.getName(), param.getName());
                                events.add(SimpleConditionEvent.violated(constructor, message));
                            }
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

    /**
     * Luật 10 (P7 §6.1): com.hms.domain.. không được phụ thuộc ngược vào com.hms.application..
     */
    @ArchTest
    public static final ArchRule domain_should_not_depend_on_application =
        noClasses().that().resideInAPackage("com.hms.domain..")
            .should().dependOnClassesThat()
            .resideInAPackage("com.hms.application..");

    /**
     * Luật 11 (P7 §6.1): Không có vòng phụ thuộc giữa các package cấp cao com.hms.(*).. (domain, application).
     */
    @ArchTest
    public static final ArchRule no_cycles_between_top_level_packages =
        slices().matching("com.hms.(*)..")
            .should().beFreeOfCycles();
}
