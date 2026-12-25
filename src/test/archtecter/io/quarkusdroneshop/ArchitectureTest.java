package io.quarkusdroneshop;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS;
import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_THROW_GENERIC_EXCEPTIONS;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

/** アーキテクチャの適合性の検査 (品質ゲートの対象)。 */
@AnalyzeClasses(packages = "io.quarkusdroneshop.production", importOptions = ImportOption.DoNotIncludeTests.class)
public class ArchitectureTest {

    @ArchTest
    static final ArchRule 標準出力を使わない = NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS;

    @ArchTest
    static final ArchRule 汎用の例外を投げない = NO_CLASSES_SHOULD_THROW_GENERIC_EXCEPTIONS;

    @ArchTest
    static final ArchRule テスト用のライブラリに依存しない =
        noClasses().should().dependOnClassesThat().resideInAnyPackage("org.junit..");

    @ArchTest
    static final ArchRule パッケージに循環がない =
        slices().matching("io.quarkusdroneshop.production.(*)..").should().beFreeOfCycles();
}
