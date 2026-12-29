"""End-to-end validation of the plugin against the example Android project.

Replaces the old validate_plugin shell script: each scenario is a named test
with its own fresh example build directory, runnable individually, e.g.
    python3 -m unittest validation.test_plugin.PluginValidationTest.test_default_build
Assumes the plugin has been published to the local Maven repository first
(./gradlew -p svg-2-android-vector publishToMavenLocal), as in CI.
"""

import hashlib
import os
import re
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
EXAMPLE_BUILD_DIR = ROOT / "example-android-project" / "build"
VECTOR_RESOURCES_DIR = EXAMPLE_BUILD_DIR / "android-vector-resources"

TEST_FILE_HASH = "7c29d5922129a1cb5a267c01b45d5fd4973f3a632bdb0101895b2101964faa10"
ANDROID_FILE_HASH = "25d1c815ef09f97e140257dfaf69651fcc0aa65953438c587b7327e07e10191d"
CHECKLIST_FILE_HASH = "e568100119e06ff907d2bbdabd3d07c0744ee911c2f2191d13abaf5498b77f10"
TAKE_A_BATH_FILE_HASH = "5ae805f046c1c0288860f9c822fbc2e9cc51844238d39b1bfaf71368450d8513"
SPECIAL_TEST_FILE_HASH = "a9354fad6e23c8895963280d3db8ba764f646e63aeb32e786f78dd03f4ddf88b"
ELK_FILE_HASH = "9926c1e465fc4d2e15c8e456feada457a413379d0e52c85fa9229b293a910369"


class PluginValidationTest(unittest.TestCase):
    def setUp(self):
        shutil.rmtree(EXAMPLE_BUILD_DIR, ignore_errors=True)
        self.assertFalse(VECTOR_RESOURCES_DIR.exists())

    def run_gradle(self, *tasks, gradlew=None, **env_overrides):
        env = {**os.environ, **env_overrides}
        return subprocess.run(
            [str(gradlew or ROOT / "gradlew"), "-p", "example-android-project", *tasks],
            cwd=ROOT,
            env=env,
            check=False,
        ).returncode

    def assert_gradle_succeeds(self, *tasks, **kwargs):
        self.assertEqual(0, self.run_gradle(*tasks, **kwargs))

    def assert_gradle_fails(self, *tasks, **kwargs):
        self.assertNotEqual(0, self.run_gradle(*tasks, **kwargs))

    def assert_file_hash(self, relative_path, expected_hash):
        path = VECTOR_RESOURCES_DIR / relative_path
        self.assertTrue(path.is_file(), f"{path} does not exist")
        self.assertEqual(expected_hash, hashlib.sha256(path.read_bytes()).hexdigest())

    def assert_default_outputs(self, include_take_a_bath=True):
        self.assertTrue(VECTOR_RESOURCES_DIR.is_dir())
        self.assert_file_hash("internalNormalRelease/drawable/test.xml", TEST_FILE_HASH)
        self.assert_file_hash(
            "internalNormalDebugAndroidTest/drawable/android.xml", ANDROID_FILE_HASH
        )
        self.assert_file_hash(
            "prodNormalRelease/drawable-en/checklist.xml", CHECKLIST_FILE_HASH
        )
        if include_take_a_bath:
            self.assert_file_hash(
                "internalNormalRelease/drawable/take_a_bath.xml", TAKE_A_BATH_FILE_HASH
            )
            self.assert_file_hash(
                "prodNormalRelease/drawable/take_a_bath.xml", TAKE_A_BATH_FILE_HASH
            )
        self.assert_file_hash(
            "internalSpecialRelease/drawable/test.xml", SPECIAL_TEST_FILE_HASH
        )

    def test_default_build(self):
        self.assert_gradle_succeeds("assemble", "assembleAndroidTest")
        self.assert_default_outputs()

    def test_only_final_svg_extension_is_replaced(self):
        self.assert_gradle_succeeds(
            "ConvertSvgToXml-internalNormalRelease",
            ALTERNATIVE_RES_DIR="alternative_res/dotted_svg",
        )
        drawable = VECTOR_RESOURCES_DIR / "internalNormalRelease" / "drawable"
        self.assertTrue((drawable / "com.app.svgprovider.image-myimage.xml").is_file())
        self.assertFalse((drawable / "com.app.xmlprovider.image-myimage.xml").exists())

    def test_nonexistent_svg_res_dir_fails(self):
        self.assert_gradle_fails("assemble", TEST_SVG_RES_DIR_NAME="svgresinvalid")

    def test_svg_res_dir_build(self):
        self.assert_gradle_succeeds(
            "assemble", "assembleAndroidTest", TEST_SVG_RES_DIR_NAME="svgres"
        )
        self.assert_default_outputs(include_take_a_bath=False)
        self.assert_file_hash("internalNormalRelease/drawable/elk.xml", ELK_FILE_HASH)
        self.assert_file_hash("prodNormalRelease/drawable/elk.xml", ELK_FILE_HASH)

    def test_bad_alternative_res_dirs_fail(self):
        # The shell script's build_with_failure took a FAIL_ON_WARNING argument
        # but always set it to true, so its false/true pairs were identical
        # runs. Each directory is run once here, preserving observable
        # coverage; honoring false is a separate behavior change.
        for alternative_res_dir in [
            "",
            "alternative_res/empty_svg",
            "alternative_res/invalid_svg",
            "alternative_res/not_svg",
        ]:
            with self.subTest(alternative_res_dir=alternative_res_dir):
                shutil.rmtree(EXAMPLE_BUILD_DIR, ignore_errors=True)
                self.assert_gradle_fails(
                    "assemble",
                    FAIL_ON_WARNING="true",
                    ALTERNATIVE_RES_DIR=alternative_res_dir,
                )

    def test_agp_8_10_with_gradle_8_11_1(self):
        # Oldest supported combination. The example has no res-source-dir
        # workaround, so a green assemble also proves the generated resources
        # are merged via addGeneratedSourceDirectory on AGP 8.10. Run a temp
        # copy of the wrapper pinned to 8.11.1 so the checked-in wrapper
        # properties are never modified.
        with tempfile.TemporaryDirectory() as temp_dir:
            wrapper_dir = Path(temp_dir) / "gradle" / "wrapper"
            wrapper_dir.mkdir(parents=True)
            shutil.copy(ROOT / "gradlew", temp_dir)
            shutil.copy(ROOT / "gradle" / "wrapper" / "gradle-wrapper.jar", wrapper_dir)
            properties = (ROOT / "gradle" / "wrapper" / "gradle-wrapper.properties").read_text()
            (wrapper_dir / "gradle-wrapper.properties").write_text(
                re.sub(r"gradle-[0-9.]*-bin", "gradle-8.11.1-bin", properties)
            )
            self.assert_gradle_succeeds(
                "assemble",
                gradlew=Path(temp_dir) / "gradlew",
                TEST_AGP_VERSION="8.10.0",
                TEST_COMPILE_SDK="35",
                TEST_TARGET_SDK="35",
            )
        self.assertTrue(
            (VECTOR_RESOURCES_DIR / "prodNormalRelease/drawable-en/checklist.xml").is_file()
        )
        self.assertTrue(
            (VECTOR_RESOURCES_DIR / "internalSpecialRelease/drawable/test.xml").is_file()
        )


if __name__ == "__main__":
    unittest.main()
