#!/usr/bin/env python3
"""Dependency-free Java 21 build and independent reference checks."""
from pathlib import Path
import argparse,os,shutil,subprocess,sys
root=Path(__file__).resolve().parents[1]
p=argparse.ArgumentParser(description=__doc__);p.add_argument('--java-home',type=Path);args=p.parse_args()
home=args.java_home or (Path(os.environ['JAVA_HOME']) if os.environ.get('JAVA_HOME') else None)
java=str(home/'bin'/('java.exe' if os.name=='nt' else 'java')) if home else shutil.which('java')
if not java:p.error('Java 21 is required')
classes=root/'target/classes';classes.mkdir(parents=True,exist_ok=True)
for old in ['ModelVerification.class','AdversarialVerification.class']:
 (classes/'io/modelforge'/old).unlink(missing_ok=True)
if classes.exists():shutil.rmtree(classes)
classes.mkdir(parents=True)
sources=sorted(str(p) for p in (root/'src/main/java').rglob('*.java'))
tests=sorted(str(p) for p in (root/'src/test/java').rglob('*.java'))
testclasses=root/'target/test-classes';testclasses.mkdir(exist_ok=True)
# Full JDK supplies javac; some runtimes expose the compiler module without a javac launcher.
javac=str(home/'bin'/('javac.exe' if os.name=='nt' else 'javac')) if home else shutil.which('javac')
compiler=[javac,'--release','21'] if javac and Path(javac).is_file() else [java,'--module','jdk.compiler/com.sun.tools.javac.Main','-source','21','-target','21']
subprocess.run(compiler+['-encoding','UTF-8','-Xlint:all','-Werror','-d',str(classes)]+sources,check=True,cwd=root)
(classes/'schemas').mkdir(exist_ok=True)
for schema in (root/'schemas').glob('*.json'):shutil.copyfile(schema,classes/'schemas'/schema.name)
shutil.copytree(root/'ui',classes/'ui',dirs_exist_ok=True)
subprocess.run(compiler+['-encoding','UTF-8','-Xlint:all','-Werror','-cp',str(classes),'-d',str(testclasses)]+tests,check=True,cwd=root)
classpath=str(classes)+os.pathsep+str(testclasses)
subprocess.run([java,'-Xmx512m','-cp',classpath,'io.modelforge.ModelVerification',str(root)],check=True,cwd=root)
subprocess.run([java,'-Xmx512m','-cp',classpath,'io.modelforge.AdversarialVerification',str(root)],check=True,cwd=root)
subprocess.run([java,'-Xmx512m','-cp',classpath,'io.modelforge.CliVerification',str(root)],check=True,cwd=root)
subprocess.run([java,'-Xmx512m','-cp',classpath,'io.modelforge.StrategyVerification',str(root)],check=True,cwd=root)
subprocess.run([java,'-Xmx512m','-cp',classpath,'io.modelforge.ResourceVerification',str(root)],check=True,cwd=root)
subprocess.run([java,'--module','jdk.jartool/sun.tools.jar.Main','--create','--date=2026-12-11T00:00:00Z','--file',str(root/'target/modelforge.jar'),'--main-class','io.modelforge.Main','-C',str(classes),'.'],check=True,cwd=root)
print('BUILD_AND_REFERENCE_CHECKS_PASS',root/'target/modelforge.jar')
