#!/usr/bin/env sh

##############################################################################
##
##  Gradle start up script for POSIX generated for this project.
##  It runs org.gradle.wrapper.GradleWrapperMain using the pinned Gradle 8.9
##  distribution declared in gradle/wrapper/gradle-wrapper.properties.
##
##############################################################################

# Resolve links: $0 may be a link.
PRG="$0"
while [ -h "$PRG" ] ; do
    ls_out=`ls -ld "$PRG"`
    link=`expr "$ls_out" : '.*-> \(.*\)$'`
    if expr "$link" : '/.*' > /dev/null; then
        PRG="$link"
    else
        PRG=`dirname "$PRG"`"/$link"
    fi
done
SAVED="`pwd`"
cd "`dirname \"$PRG\"`/" >/dev/null
APP_HOME="`pwd -P`"
cd "$SAVED" >/dev/null

CLASSPATH="$APP_HOME/gradle/wrapper/gradle-wrapper.jar"

# Fail early with an actionable message if the wrapper JAR was not checked in.
if [ ! -f "$CLASSPATH" ]; then
    echo "ERROR: Gradle wrapper JAR is missing: $CLASSPATH" >&2
    echo "Run the bootstrap script to download it:" >&2
    echo "  sh \"$APP_HOME/scripts/bootstrap-gradle-wrapper.sh\"" >&2
    exit 1
fi

# Determine the Java command to use to start the JVM.
if [ -n "$JAVA_HOME" ] ; then
    if [ -x "$JAVA_HOME/jre/sh/java" ] ; then
        # IBM JDK's backward compatibility directory.
        JAVACMD="$JAVA_HOME/jre/sh/java"
    else
        JAVACMD="$JAVA_HOME/bin/java"
    fi
    if [ ! -x "$JAVACMD" ] ; then
        echo "ERROR: JAVA_HOME is set to an invalid directory: $JAVA_HOME" >&2
        echo "Set JAVA_HOME to a JDK 17 installation and try again." >&2
        exit 1
    fi
else
    JAVACMD="java"
    if ! command -v java >/dev/null 2>&1; then
        echo "ERROR: JAVA_HOME is not set and no 'java' command could be found." >&2
        echo "Set JAVA_HOME to a JDK 17 installation and try again." >&2
        exit 1
    fi
fi

DEFAULT_JVM_OPTS="-Dorg.gradle.appname=gradlew"

exec "$JAVACMD" $DEFAULT_JVM_OPTS $JAVA_OPTS $GRADLE_OPTS \
    -classpath "$CLASSPATH" \
    org.gradle.wrapper.GradleWrapperMain "$@"
