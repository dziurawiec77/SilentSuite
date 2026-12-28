import concurrent.futures,subprocess,os,zipfile
libs="""junit junit 4.13.2
org.hamcrest hamcrest-core 1.3
javax.inject javax.inject 1
javax.annotation javax.annotation-api 1.3.2
org.conscrypt conscrypt-openjdk-uber 2.5.2
org.yaml snakeyaml 2.3
com.google.testparameterinjector test-parameter-injector 1.18
com.google.guava guava 33.3.1-jre
com.google.guava failureaccess 1.0.2
com.google.auto.value auto-value-annotations 1.11.0
com.google.errorprone error_prone_annotations 2.33.0
org.ow2.asm asm 9.7.1
org.ow2.asm asm-tree 9.7.1
org.ow2.asm asm-util 9.7.1
org.ow2.asm asm-commons 9.7.1
org.ow2.asm asm-analysis 9.7.1
androidx.test monitor 1.7.2
androidx.test.espresso espresso-idling-resource 3.6.1
org.jsoup jsoup 1.18.3
org.bouncycastle bcprov-jdk18on 1.82
org.robolectric android-all 13-robolectric-9030017
org.robolectric android-all 15-robolectric-12650502
org.robolectric nativeruntime-dist-compat 1.0.16""".splitlines()
libs+=['org.robolectric '+n+' 4.14.1' for n in 'robolectric annotations junit pluginapi resources sandbox utils utils-reflector plugins-maven-dependency-resolver shadows-framework shadowapi nativeruntime'.split()]
def f(lib):
 g,n,v=lib.split();google=g.startswith('androidx');base='https://dl.google.com/dl/android/maven2/' if google else 'https://repo.maven.apache.org/maven2/'
 name=n+'-'+v+('.aar' if google else '.jar')
 url=base+g.replace('.','/')+'/'+n+'/'+v+'/'+name
 if not os.path.exists(name):subprocess.run(['curl','-fsSL','--retry','2',url,'-o',name],check=True)
 if google:open(n+'.jar','wb').write(zipfile.ZipFile(name).read('classes.jar'))
with concurrent.futures.ThreadPoolExecutor(12) as pool:list(pool.map(f,libs))
