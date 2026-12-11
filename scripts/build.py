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
sources=sorted(str(p) for d in ['src/main/java','src/test/java'] for p in (root/d).rglob('*.java'))
# Full JDK supplies javac; some runtimes expose the compiler module without a javac launcher.
javac=str(home/'bin'/('javac.exe' if os.name=='nt' else 'javac')) if home else shutil.which('javac')
compiler=[javac,'--release','21'] if javac and Path(javac).is_file() else [java,'--module','jdk.compiler/com.sun.tools.javac.Main','-source','21','-target','21']
subprocess.run(compiler+['-encoding','UTF-8','-Xlint:all','-Werror','-d',str(classes)]+sources,check=True,cwd=root)
subprocess.run([java,'-Xmx512m','-cp',str(classes),'io.modelforge.ModelVerification',str(root)],check=True,cwd=root)
subprocess.run([java,'--module','jdk.jartool/sun.tools.jar.Main','--create','--file',str(root/'target/modelforge.jar'),'--main-class','io.modelforge.Main','-C',str(classes),'io/modelforge'],check=True,cwd=root)
print('BUILD_AND_REFERENCE_CHECKS_PASS',root/'target/modelforge.jar')
