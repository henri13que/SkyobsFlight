require 'json'

package = JSON.parse(File.read(File.join(__dir__, 'package.json')))

Pod::Spec.new do |s|
  s.name = 'SkyobsKeychain'
  s.version = package['version']
  s.summary = package['description']
  s.license = package['license']
  s.homepage = 'https://github.com/henri13que/SkyobsFlight'
  s.author = 'SkyObs'
  s.source = { :path => '.' }
  s.source_files = 'ios/Sources/SkyObsKeychainPlugin/**/*.{swift,h,m}'
  s.resource_bundles = { 'SkyobsKeychainPrivacy' => ['ios/Sources/SkyObsKeychainPlugin/PrivacyInfo.xcprivacy'] }
  s.ios.deployment_target = '14.0'
  s.swift_version = '5.1'
  s.frameworks = 'Security'
  s.dependency 'Capacitor'
end
